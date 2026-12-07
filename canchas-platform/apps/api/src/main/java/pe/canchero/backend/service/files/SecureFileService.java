package pe.canchero.backend.service.files;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.canchero.backend.service.PaymentCrypto;
import pe.canchero.backend.service.Roles;
import pe.canchero.backend.service.files.FileDomainModels.AllowedFileType;
import pe.canchero.backend.service.files.FileDomainModels.AntivirusResult;
import pe.canchero.backend.service.files.FileDomainModels.AuditEntryDto;
import pe.canchero.backend.service.files.FileDomainModels.FileContext;
import pe.canchero.backend.service.files.FileDomainModels.FileMetadataDto;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import pe.canchero.backend.service.files.FileDomainModels.GpsMetadata;
import pe.canchero.backend.service.files.FileDomainModels.QuotaDto;
import pe.canchero.backend.service.files.FileDomainModels.RejectedAttemptDto;
import pe.canchero.backend.service.files.FileDomainModels.SanitizedImage;
import pe.canchero.backend.service.files.FileDomainModels.ServedFileContent;
import pe.canchero.backend.service.files.FileDomainModels.SignedUrlResponse;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitRequest;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitResponse;
import pe.canchero.backend.web.dto.AuthUserDto;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Servicio único y reutilizable de carga segura de archivos (Fase 2).
 * Flujo: pendiente (cuarentena) -> validación magic bytes + saneamiento + AV -> limpio | rechazado.
 */
@Service
public class SecureFileService {

    /** Las fotos heredadas también se inspeccionan antes de almacenar sus píxeles limpios. */
    public String sanitizeInlineImage(String source) {
        String prefix = "data:image/jpeg;base64,";
        if (source == null || !source.startsWith(prefix) || source.length() > 150_000) {
            throw new FileRejectionException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "La foto debe ser JPEG y pesar menos de 110 KB");
        }
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(source.substring(prefix.length())); }
        catch (IllegalArgumentException ex) {
            throw new FileRejectionException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Imagen inválida");
        }
        if (magicBytesDetector.detectStrict(bytes) != AllowedFileType.JPEG) {
            throw new FileRejectionException(HttpStatus.BAD_REQUEST, "INVALID_IMAGE", "Imagen inválida");
        }
        antivirusRouter.scanOrThrow(bytes);
        var clean = imageSanitizer.sanitize(bytes, AllowedFileType.JPEG, false);
        if (clean.width() > 1600 || clean.height() > 1600) throw new FileRejectionException(HttpStatus.BAD_REQUEST, "IMAGE_TOO_LARGE", "La foto debe medir como máximo 1600 píxeles por lado");
        String result = prefix + Base64.getEncoder().encodeToString(clean.bytes());
        if (result.length() > 150_000) throw new FileRejectionException(HttpStatus.BAD_REQUEST, "IMAGE_TOO_LARGE", "Optimiza la foto antes de guardarla");
        return result;
    }

    public static final UUID PUBLIC_VIEWER_ID = new UUID(0L, 0L);
    public static final List<Integer> RESPONSIVE_WIDTHS = List.of(480, 960, 1600);

    public record PostMediaUrls(String url, String srcSet, String webpSrcSet, String downloadUrl) {}

    private static final Set<String> EXPLICIT_BLOCKED_EXTENSIONS =
            Set.of(
                    "exe", "dll", "bat", "cmd", "sh", "bash", "ps1", "msi", "apk", "jar", "com", "scr",
                    "vbs", "js", "mjs", "cjs", "ts", "svg", "svgz", "html", "htm", "xhtml", "xml",
                    "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "docm", "xlsm", "pptm", "dotm");

    private final JdbcTemplate jdbc;
    private final FileUploadProperties properties;
    private final FileRateLimiter rateLimiter;
    private final FileAccessPolicy accessPolicy;
    private final MagicBytesDetector magicBytesDetector;
    private final ImageSanitizer imageSanitizer;
    private final PdfSecurityScanner pdfScanner;
    private final DocxSecurityScanner docxScanner;
    private final AntivirusRouter antivirusRouter;
    private final SensitiveEnvelopeCrypto envelopeCrypto;
    private final StorageObjectClient storage;
    private final Clock clock;

    @Autowired
    public SecureFileService(
            JdbcTemplate jdbc,
            FileUploadProperties properties,
            FileRateLimiter rateLimiter,
            FileAccessPolicy accessPolicy,
            MagicBytesDetector magicBytesDetector,
            ImageSanitizer imageSanitizer,
            PdfSecurityScanner pdfScanner,
            DocxSecurityScanner docxScanner,
            AntivirusRouter antivirusRouter,
            SensitiveEnvelopeCrypto envelopeCrypto,
            StorageRouter storage) {
        this(
                jdbc,
                properties,
                rateLimiter,
                accessPolicy,
                magicBytesDetector,
                imageSanitizer,
                pdfScanner,
                docxScanner,
                antivirusRouter,
                envelopeCrypto,
                storage,
                Clock.systemUTC());
    }

    public SecureFileService(
            JdbcTemplate jdbc,
            FileUploadProperties properties,
            FileRateLimiter rateLimiter,
            FileAccessPolicy accessPolicy,
            MagicBytesDetector magicBytesDetector,
            ImageSanitizer imageSanitizer,
            PdfSecurityScanner pdfScanner,
            DocxSecurityScanner docxScanner,
            AntivirusRouter antivirusRouter,
            SensitiveEnvelopeCrypto envelopeCrypto,
            StorageObjectClient storage,
            Clock clock) {
        this.jdbc = jdbc;
        this.properties = properties;
        this.rateLimiter = rateLimiter;
        this.accessPolicy = accessPolicy;
        this.magicBytesDetector = magicBytesDetector;
        this.imageSanitizer = imageSanitizer;
        this.pdfScanner = pdfScanner;
        this.docxScanner = docxScanner;
        this.antivirusRouter = antivirusRouter;
        this.envelopeCrypto = envelopeCrypto;
        this.storage = storage;
        this.clock = clock;
    }

    public UploadInitResponse initUpload(
            AuthUserDto user, String clientIp, String userAgent, UploadInitRequest request) {
        UUID userId = parseUuid(user.id());
        if (!rateLimiter.tryConsume(userId, clientIp)) {
            FileRejectionException ex =
                    new FileRejectionException(
                            HttpStatus.TOO_MANY_REQUESTS,
                            "RATE_LIMIT_EXCEEDED",
                            "Has superado el límite temporal de subidas. Espera un minuto e intenta de nuevo");
            recordRejection(userId, clientIp, request == null ? null : request.context(), ex, null, null);
            throw ex;
        }

        if (request == null) {
            throw new FileRejectionException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Solicitud inválida");
        }

        FileContext context;
        try {
            context = FileContext.parse(request.context());
        } catch (FileRejectionException ex) {
            recordRejection(
                    userId,
                    clientIp,
                    request.context(),
                    ex,
                    request.declaredMimeType(),
                    request.declaredSizeBytes());
            throw ex;
        }

        try {
            String resourceId = normalizeResourceId(request.resourceId());
            accessPolicy.assertCanUpload(user, context, resourceId);

            String declaredName = Objects.toString(request.originalName(), "").trim();
            validateDeclaredFilename(declaredName);
            AllowedFileType declaredType = resolveDeclaredType(declaredName, request.declaredMimeType());
            if (context == FileContext.PUBLIC_IMAGE && !declaredType.isImage()) {
                throw new FileRejectionException(HttpStatus.BAD_REQUEST, "IMAGE_REQUIRED", "Solo se pueden publicar imágenes JPG, PNG o WebP");
            }

            long declaredSize =
                    request.declaredSizeBytes() == null ? 0L : request.declaredSizeBytes();
            long maxAllowed = properties.maxBytesFor(declaredType);
            if (declaredSize <= 0 || declaredSize > maxAllowed) {
                throw new FileRejectionException(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "SIZE_LIMIT_EXCEEDED",
                        "El tamaño máximo permitido para este formato es de "
                                + (maxAllowed / (1024 * 1024))
                                + " MB");
            }

            int maxForEntity = properties.maxFilesFor(context);
            if (resourceId != null) {
                Integer currentCount = context == FileContext.CHAT_MESSAGE
                        ? jdbc.queryForObject("""
                            select count(*) from public.archivo_seguro f
                            where f.contexto=? and f.id_recurso=? and f.id_propietario=?
                              and f.estado in ('pendiente','limpio')
                              and not exists (select 1 from public.chat_mensaje_adjunto a where a.id_archivo=f.id_archivo)
                            """, Integer.class, context.name(), resourceId, userId)
                        : jdbc.queryForObject("""
                            select count(*) from public.archivo_seguro
                            where contexto=? and id_recurso=? and estado in ('pendiente','limpio')
                            """, Integer.class, context.name(), resourceId);
                if (currentCount != null && currentCount >= maxForEntity) {
                    throw new FileRejectionException(
                            HttpStatus.CONFLICT,
                            "MAX_FILES_PER_ENTITY_EXCEEDED",
                            "Alcanzaste el límite de " + maxForEntity + " archivos para este elemento");
                }
            }

            long usedBytes = currentUsedBytes(userId);
            if (usedBytes + declaredSize > properties.userQuotaBytes()) {
                throw new FileRejectionException(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "USER_QUOTA_EXCEEDED",
                        "Superaste tu cuota máxima de almacenamiento disponible");
            }

            int requestedChunks = request.totalChunks() == null ? 1 : request.totalChunks();
            int expectedChunks =
                    (int) Math.max(1L, Math.ceil((double) declaredSize / properties.chunkSizeBytes()));
            if (requestedChunks < 1 || requestedChunks > 64 || requestedChunks < expectedChunks - 1) {
                throw new FileRejectionException(
                        HttpStatus.BAD_REQUEST, "INVALID_CHUNK_PLAN", "Plan de transferencia por chunks inválido");
            }

            UUID fileId = UUID.randomUUID();
            String bucket = properties.bucketFor(context);
            boolean sensitive = context.isSensitive();
            String subType = sanitizeSubType(request.subType());
            boolean useDirect =
                    "PRESIGNED_DIRECT".equalsIgnoreCase(Objects.toString(request.preferredMode(), ""))
                            && requestedChunks == 1
                            && storage.supportsDirectPresignedUpload();

            String quarantineKey = "quarantine/" + context.name().toLowerCase(Locale.ROOT) + "/" + fileId;
            String presignedUrl = null;
            String uploadMode = "CHUNKED_API";
            int finalTotalChunks = requestedChunks;

            if (useDirect) {
                var signedOpt = storage.createSignedUploadUrl(bucket, quarantineKey + "/raw.bin");
                if (signedOpt.isPresent()) {
                    presignedUrl = signedOpt.get();
                    uploadMode = "PRESIGNED_DIRECT";
                    quarantineKey = quarantineKey + "/raw.bin";
                    finalTotalChunks = 1;
                }
            }

            Timestamp retentionTs =
                    sensitive
                            ? Timestamp.from(
                                    clock.instant().plus(properties.sensitiveRetentionDays(), ChronoUnit.DAYS))
                            : null;

            jdbc.update(
                    """
                    insert into public.archivo_seguro (
                        id_archivo, id_propietario, contexto, id_recurso, subtipo_documento,
                        bucket, clave_cuarentena, sensible, estado, tamano_declarado_bytes,
                        total_chunks, chunks_recibidos, retencion_hasta
                    ) values (?, ?, ?, ?, ?, ?, ?, ?, 'pendiente', ?, ?, 0, ?)
                    """,
                    fileId,
                    userId,
                    context.name(),
                    resourceId,
                    subType,
                    bucket,
                    quarantineKey,
                    sensitive,
                    declaredSize,
                    finalTotalChunks,
                    retentionTs);

            recordAudit(
                    fileId,
                    userId,
                    user.rol(),
                    "UPLOAD_INIT",
                    clientIp,
                    userAgent,
                    "context=" + context.name() + ",mode=" + uploadMode);

            return new UploadInitResponse(
                    fileId,
                    "pendiente",
                    uploadMode,
                    presignedUrl,
                    properties.chunkSizeBytes(),
                    finalTotalChunks,
                    maxAllowed,
                    bucket);
        } catch (FileRejectionException ex) {
            recordRejection(
                    userId,
                    clientIp,
                    context.name(),
                    ex,
                    request.declaredMimeType(),
                    request.declaredSizeBytes());
            throw ex;
        }
    }

    public void uploadChunk(
            AuthUserDto user, String clientIp, UUID fileId, int chunkIndex, byte[] chunkBytes) {
        UUID userId = parseUuid(user.id());
        if (!rateLimiter.tryConsume(userId, clientIp)) {
            FileRejectionException ex =
                    new FileRejectionException(
                            HttpStatus.TOO_MANY_REQUESTS,
                            "RATE_LIMIT_EXCEEDED",
                            "Demasiadas peticiones de subida. Espera un momento");
            recordRejection(userId, clientIp, null, ex, null, chunkBytes == null ? null : (long) chunkBytes.length);
            throw ex;
        }

        FileRow row = requireFileRow(fileId);
        if (!row.ownerId.equals(userId)) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN, "UPLOAD_FORBIDDEN", "No puedes subir partes a este archivo");
        }
        if (!"pendiente".equals(row.estado)) {
            throw new FileRejectionException(
                    HttpStatus.CONFLICT, "UPLOAD_NOT_PENDING", "La carga ya fue finalizada o cancelada");
        }
        if (chunkIndex < 0 || chunkIndex >= row.totalChunks) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "INVALID_CHUNK_INDEX", "Índice de chunk fuera de rango");
        }
        if (chunkBytes == null || chunkBytes.length == 0 || chunkBytes.length > properties.chunkSizeBytes()) {
            FileRejectionException ex =
                    new FileRejectionException(
                            HttpStatus.PAYLOAD_TOO_LARGE,
                            "CHUNK_SIZE_EXCEEDED",
                            "El fragmento excede el tamaño máximo permitido por chunk");
            recordRejection(userId, clientIp, row.context.name(), ex, null, chunkBytes == null ? 0L : (long) chunkBytes.length);
            throw ex;
        }

        String partKey = row.quarantineKey + "/part-" + chunkIndex + ".bin";
        storage.putObject(row.bucket, partKey, chunkBytes, "application/octet-stream");
        jdbc.update(
                """
                update public.archivo_seguro
                set chunks_recibidos = least(total_chunks, greatest(chunks_recibidos, ?)),
                    actualizado_en = now()
                where id_archivo = ? and estado = 'pendiente'
                """,
                chunkIndex + 1,
                fileId);
    }

    public void abortUpload(AuthUserDto user, String clientIp, String userAgent, UUID fileId) {
        UUID userId = parseUuid(user.id());
        FileRow row = requireFileRow(fileId);
        if (!row.ownerId.equals(userId) && !Roles.isSuperAdmin(user.rol())) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN, "ABORT_FORBIDDEN", "No tienes permiso para cancelar esta carga");
        }
        if (!"pendiente".equals(row.estado)) {
            return;
        }
        cleanupQuarantine(row);
        jdbc.update(
                """
                update public.archivo_seguro
                set estado = 'eliminado',
                    eliminado_en = now(),
                    eliminado_por = ?,
                    motivo_eliminacion = 'Upload cancelado por el usuario',
                    actualizado_en = now()
                where id_archivo = ?
                """,
                userId,
                fileId);
        recordAudit(fileId, userId, user.rol(), "DELETE", clientIp, userAgent, "Abort pendiente");
    }

    public FileMetadataDto completeUpload(
            AuthUserDto user, String clientIp, String userAgent, UUID fileId) {
        UUID userId = parseUuid(user.id());
        FileRow row = requireFileRow(fileId);
        if (!row.ownerId.equals(userId)) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN, "COMPLETE_FORBIDDEN", "No puedes finalizar la carga de otro usuario");
        }
        if (!"pendiente".equals(row.estado)) {
            throw new FileRejectionException(
                    HttpStatus.CONFLICT, "UPLOAD_NOT_PENDING", "Este archivo ya fue procesado");
        }

        try {
            accessPolicy.assertCanUpload(user, row.context, row.resourceId);

            byte[] rawBytes = assembleQuarantineBytes(row);
            long absoluteCeiling = Math.max(properties.maxImageBytes(), properties.maxDocumentBytes());
            if (rawBytes.length == 0 || rawBytes.length > absoluteCeiling) {
                throw new FileRejectionException(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "SIZE_LIMIT_EXCEEDED",
                        "El tamaño real del archivo excede el límite permitido");
            }

            // 1. Magic bytes obligatorios en servidor (ignora nombre original y Content-Type declarado)
            AllowedFileType detectedType = magicBytesDetector.detectStrict(rawBytes);
            if (row.context == FileContext.PUBLIC_IMAGE && !detectedType.isImage()) {
                throw new FileRejectionException(HttpStatus.BAD_REQUEST, "IMAGE_REQUIRED", "El contenido debe ser una imagen válida");
            }

            // 2. Tamaño máximo real por tipo detectado
            long typeMaxBytes = properties.maxBytesFor(detectedType);
            if (rawBytes.length > typeMaxBytes) {
                throw new FileRejectionException(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "SIZE_LIMIT_EXCEEDED",
                        "El archivo "
                                + detectedType.extension().toUpperCase(Locale.ROOT)
                                + " excede el máximo de "
                                + (typeMaxBytes / (1024 * 1024))
                                + " MB");
            }

            // 3. Escaneo antivirus obligatorio sobre el binario recibido ANTES de decodificar o recodificar
            AntivirusResult av = antivirusRouter.scanOrThrow(rawBytes);

            // 4. Reprocesamiento de imágenes / inspección activa de PDF y DOCX
            byte[] cleanBytes;
            AllowedFileType storedType;
            Integer widthPx = null;
            Integer heightPx = null;
            GpsMetadata gps = null;

            if (detectedType.isImage()) {
                SanitizedImage sanitized =
                        imageSanitizer.sanitize(
                                rawBytes, detectedType, row.context.preserveGpsBeforeStrip());
                cleanBytes = sanitized.bytes();
                storedType = sanitized.actualType();
                widthPx = sanitized.width();
                heightPx = sanitized.height();
                gps = sanitized.gpsMetadata();
            } else if (detectedType == AllowedFileType.PDF) {
                pdfScanner.inspect(rawBytes);
                cleanBytes = rawBytes;
                storedType = AllowedFileType.PDF;
            } else {
                docxScanner.inspect(rawBytes);
                cleanBytes = rawBytes;
                storedType = AllowedFileType.DOCX;
            }

            // 5. Nombre UUID completamente nuevo (nunca el nombre original) + ruta por fecha y contexto
            ZonedDateTime nowUtc = clock.instant().atZone(ZoneOffset.UTC);
            String objectKey =
                    String.format(
                            Locale.ROOT,
                            "clean/%s/%04d/%02d/%s.%s",
                            row.context.name().toLowerCase(Locale.ROOT),
                            nowUtc.getYear(),
                            nowUtc.getMonthValue(),
                            fileId,
                            storedType.extension());

            String sha256 = sha256Hex(cleanBytes);
            if (row.sensitive && !envelopeCrypto.isEnabled()) {
                throw new FileRejectionException(HttpStatus.SERVICE_UNAVAILABLE, "ENCRYPTION_UNAVAILABLE", "El cifrado de documentos sensibles no está configurado");
            }
            boolean appEncrypted = row.sensitive;
            byte[] payloadToStore =
                    appEncrypted ? envelopeCrypto.encrypt(cleanBytes, fileId, row.bucket, objectKey) : cleanBytes;
            String storageMime = appEncrypted ? "application/octet-stream" : storedType.mimeType();

            storage.putObject(row.bucket, objectKey, payloadToStore, storageMime);
            cleanupQuarantine(row);

            jdbc.update(
                    """
                    update public.archivo_seguro
                    set estado = 'limpio',
                        clave_objeto = ?,
                        cifrado_aplicacion = ?,
                        mime_real = ?,
                        extension_real = ?,
                        tamano_real_bytes = ?,
                        sha256 = ?,
                        ancho_px = ?,
                        alto_px = ?,
                        gps_latitud = ?,
                        gps_longitud = ?,
                        gps_capturado_en = ?,
                        escaneo_av_estado = ?,
                        escaneo_av_motor = ?,
                        escaneo_av_firma = ?,
                        escaneo_av_en = now(),
                        actualizado_en = now()
                    where id_archivo = ?
                    """,
                    objectKey,
                    appEncrypted,
                    storedType.mimeType(),
                    storedType.extension(),
                    (long) cleanBytes.length,
                    sha256,
                    widthPx,
                    heightPx,
                    gps != null ? gps.latitude() : null,
                    gps != null ? gps.longitude() : null,
                    gps != null && gps.capturedAt() != null ? Timestamp.from(gps.capturedAt()) : null,
                    av.status(),
                    av.engine(),
                    av.signature(),
                    fileId);

            if (row.sensitive) {
                recordAudit(
                        fileId,
                        userId,
                        user.rol(),
                        "UPLOAD_COMPLETE",
                        clientIp,
                        userAgent,
                        "clean_sha256=" + sha256 + ",appEncrypted=" + appEncrypted);
            }

            return toMetadataDto(requireFileRow(fileId));
        } catch (FileRejectionException ex) {
            markRejected(row, ex);
            recordRejection(
                    userId,
                    clientIp,
                    row.context.name(),
                    ex,
                    null,
                    row.declaredSizeBytes);
            throw ex;
        }
    }

    public FileMetadataDto getMetadata(
            AuthUserDto viewer, String clientIp, String userAgent, UUID fileId) {
        FileRow row = requireFileRow(fileId);
        if (!"limpio".equals(row.estado)) {
            throw new FileRejectionException(
                    HttpStatus.NOT_FOUND, "FILE_NOT_AVAILABLE", "El archivo no está disponible");
        }
        try {
            accessPolicy.assertCanAccess(viewer, row.context, row.ownerId, row.resourceId, row.sensitive);
        } catch (FileRejectionException ex) {
            if (row.sensitive) {
                recordAudit(
                        fileId,
                        parseUuid(viewer.id()),
                        viewer.rol(),
                        "ACCESS_DENIED",
                        clientIp,
                        userAgent,
                        ex.rejectionCode());
            }
            throw ex;
        }
        if (row.sensitive) {
            recordAudit(
                    fileId,
                    parseUuid(viewer.id()),
                    viewer.rol(),
                    "VIEW_METADATA",
                    clientIp,
                    userAgent,
                    null);
        }
        return toMetadataDto(row);
    }

    public SignedUrlResponse issueSignedUrl(
            AuthUserDto viewer,
            String clientIp,
            String userAgent,
            UUID fileId,
            boolean inlineRequested) {
        FileRow row = requireFileRow(fileId);
        if (!"limpio".equals(row.estado)) {
            throw new FileRejectionException(
                    HttpStatus.NOT_FOUND, "FILE_NOT_AVAILABLE", "El archivo no está disponible");
        }
        UUID viewerId = parseUuid(viewer.id());
        try {
            accessPolicy.assertCanAccess(viewer, row.context, row.ownerId, row.resourceId, row.sensitive);
        } catch (FileRejectionException ex) {
            if (row.sensitive) {
                recordAudit(
                        fileId,
                        viewerId,
                        viewer.rol(),
                        "ACCESS_DENIED",
                        clientIp,
                        userAgent,
                        ex.rejectionCode());
            }
            throw ex;
        }

        boolean isImage = row.mimeReal != null && row.mimeReal.startsWith("image/");
        String disposition = (inlineRequested && isImage) ? "inline" : "attachment";
        long ttl = properties.signedUrlTtlFor(row.sensitive);
        Instant expiresAt = clock.instant().plusSeconds(ttl);
        long expEpoch = expiresAt.getEpochSecond();
        String sig = signDownloadToken(fileId, viewerId, expEpoch, disposition);

        String url =
                "/api/files/"
                        + fileId
                        + "/content?uid="
                        + viewerId
                        + "&exp="
                        + expEpoch
                        + "&disp="
                        + disposition
                        + "&token="
                        + sig;

        recordAudit(
                fileId,
                viewerId,
                viewer.rol(),
                "VIEW_URL",
                clientIp,
                userAgent,
                "disp=" + disposition + ",ttl=" + ttl);

        return new SignedUrlResponse(
                fileId,
                url,
                expiresAt,
                ttl,
                disposition,
                row.mimeReal,
                row.extensionReal);
    }

    public PostMediaUrls buildPostMediaUrls(
            UUID fileId, UUID viewerIdOrNull, String mimeType, String extension, Integer widthPx) {
        UUID effectiveViewer = viewerIdOrNull != null ? viewerIdOrNull : PUBLIC_VIEWER_ID;
        long ttl = properties.signedUrlTtlFor(false);
        long expEpoch = clock.instant().plusSeconds(ttl).getEpochSecond();

        String downloadToken = signDownloadToken(fileId, effectiveViewer, expEpoch, "attachment", 0, null);
        String downloadUrl =
                "/api/files/"
                        + fileId
                        + "/content?uid="
                        + effectiveViewer
                        + "&exp="
                        + expEpoch
                        + "&disp=attachment&token="
                        + downloadToken;

        boolean isImage = mimeType != null && mimeType.startsWith("image/");
        if (!isImage) {
            return new PostMediaUrls(downloadUrl, null, null, downloadUrl);
        }

        String inlineToken = signDownloadToken(fileId, effectiveViewer, expEpoch, "inline", 0, null);
        String inlineUrl =
                "/api/files/"
                        + fileId
                        + "/content?uid="
                        + effectiveViewer
                        + "&exp="
                        + expEpoch
                        + "&disp=inline&token="
                        + inlineToken;

        int maxWidth = (widthPx != null && widthPx > 0) ? widthPx : 1600;
        List<String> srcSetParts = new java.util.ArrayList<>();
        for (int w : RESPONSIVE_WIDTHS) {
            if (w < maxWidth) {
                String wToken = signDownloadToken(fileId, effectiveViewer, expEpoch, "inline", w, null);
                srcSetParts.add(
                        "/api/files/"
                                + fileId
                                + "/content?uid="
                                + effectiveViewer
                                + "&exp="
                                + expEpoch
                                + "&disp=inline&w="
                                + w
                                + "&token="
                                + wToken
                                + " "
                                + w
                                + "w");
            }
        }
        srcSetParts.add(inlineUrl + " " + maxWidth + "w");
        String srcSet = String.join(", ", srcSetParts);

        String webpSrcSet = null;
        if (imageSanitizer.supportsWebpEncoding()) {
            List<String> webpParts = new java.util.ArrayList<>();
            for (int w : RESPONSIVE_WIDTHS) {
                if (w < maxWidth) {
                    String wToken =
                            signDownloadToken(fileId, effectiveViewer, expEpoch, "inline", w, "webp");
                    webpParts.add(
                            "/api/files/"
                                    + fileId
                                    + "/content?uid="
                                    + effectiveViewer
                                    + "&exp="
                                    + expEpoch
                                    + "&disp=inline&w="
                                    + w
                                    + "&fmt=webp&token="
                                    + wToken
                                    + " "
                                    + w
                                    + "w");
                }
            }
            String fullWebpToken =
                    signDownloadToken(fileId, effectiveViewer, expEpoch, "inline", 0, "webp");
            webpParts.add(
                    "/api/files/"
                            + fileId
                            + "/content?uid="
                            + effectiveViewer
                            + "&exp="
                            + expEpoch
                            + "&disp=inline&fmt=webp&token="
                            + fullWebpToken
                            + " "
                            + maxWidth
                            + "w");
            webpSrcSet = String.join(", ", webpParts);
        }

        return new PostMediaUrls(inlineUrl, srcSet, webpSrcSet, downloadUrl);
    }

    /** URL pública estable, limitada a imágenes ya inspeccionadas y explícitamente publicadas. */
    public ServedFileContent servePublicImage(UUID fileId) {
        FileRow row = requireFileRow(fileId);
        if (row.context != FileContext.PUBLIC_IMAGE || row.sensitive || row.appEncrypted
                || !"limpio".equals(row.avStatus) || !"limpio".equals(row.estado)
                || row.objectKey == null || row.mimeReal == null || !row.mimeReal.startsWith("image/")) {
            throw new FileRejectionException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Imagen no disponible");
        }
        byte[] content = storage.getObjectBounded(row.bucket, row.objectKey, properties.maxImageBytes() + 1L)
                .orElseThrow(() -> new FileRejectionException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Imagen no disponible"));
        return new ServedFileContent(content, row.mimeReal, "imagen." + row.extensionReal, "inline", false);
    }

    public ServedFileContent serveSignedContent(
            UUID fileId,
            UUID viewerId,
            long expEpoch,
            String requestedDisposition,
            String token,
            String clientIp,
            String userAgent) {
        return serveSignedContent(
                fileId, viewerId, expEpoch, requestedDisposition, null, null, token, clientIp, userAgent);
    }

    public ServedFileContent serveSignedContent(
            UUID fileId,
            UUID viewerId,
            long expEpoch,
            String requestedDisposition,
            Integer requestedWidth,
            String requestedFormat,
            String token,
            String clientIp,
            String userAgent) {
        if (viewerId == null || token == null || token.isBlank()) {
            throw new FileRejectionException(
                    HttpStatus.UNAUTHORIZED, "SIGNED_URL_INVALID", "Enlace de archivo inválido");
        }
        if (requestedWidth != null && !RESPONSIVE_WIDTHS.contains(requestedWidth)) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "INVALID_IMAGE_WIDTH", "Ancho de imagen inválido");
        }
        String format =
                (requestedFormat == null || requestedFormat.isBlank())
                        ? null
                        : requestedFormat.trim().toLowerCase(Locale.ROOT);
        if (format != null && !"webp".equals(format)) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "INVALID_IMAGE_FORMAT", "Formato de imagen inválido");
        }

        String disposition = "inline".equalsIgnoreCase(requestedDisposition) ? "inline" : "attachment";
        if (expEpoch < clock.instant().getEpochSecond()) {
            throw new FileRejectionException(
                    HttpStatus.UNAUTHORIZED, "SIGNED_URL_EXPIRED", "El enlace temporal expiró");
        }

        int width = requestedWidth == null ? 0 : requestedWidth;
        String expected = signDownloadToken(fileId, viewerId, expEpoch, disposition, width, format);
        if (!MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                token.trim().getBytes(StandardCharsets.UTF_8))) {
            throw new FileRejectionException(
                    HttpStatus.UNAUTHORIZED, "SIGNED_URL_INVALID", "Firma de enlace inválida");
        }

        FileRow row = requireFileRow(fileId);
        if (!"limpio".equals(row.estado) || row.objectKey == null) {
            throw new FileRejectionException(
                    HttpStatus.NOT_FOUND, "FILE_NOT_AVAILABLE", "Archivo no disponible");
        }

        boolean isPublicViewer = PUBLIC_VIEWER_ID.equals(viewerId);
        if (isPublicViewer) {
            if (row.sensitive
                    || row.context != FileContext.COMMUNITY_POST
                    || row.resourceId == null
                    || row.resourceId.isBlank()) {
                throw new FileRejectionException(
                        HttpStatus.FORBIDDEN,
                        "PUBLIC_ACCESS_DENIED",
                        "No tienes acceso público a este archivo");
            }
            Boolean activePost =
                    jdbc.queryForObject(
                            "select exists(select 1 from public.publicacion_perfil where id_publicacion=? and id_usuario=? and estado='A')",
                            Boolean.class,
                            parseUuid(row.resourceId),
                            row.ownerId);
            if (!Boolean.TRUE.equals(activePost)) {
                throw new FileRejectionException(
                        HttpStatus.NOT_FOUND,
                        "POST_NOT_FOUND",
                        "La publicación asociada ya no está disponible");
            }
        } else {
            AuthUserDto viewer = loadActiveUser(viewerId);
            try {
                accessPolicy.assertCanAccess(
                        viewer, row.context, row.ownerId, row.resourceId, row.sensitive);
            } catch (FileRejectionException ex) {
                if (row.sensitive) {
                    recordAudit(
                            fileId,
                            viewerId,
                            viewer.rol(),
                            "ACCESS_DENIED",
                            clientIp,
                            userAgent,
                            ex.rejectionCode());
                }
                throw ex;
            }
        }

        byte[] storedBytes =
                storage.getObjectBounded(
                                row.bucket,
                                row.objectKey,
                                properties.maxDocumentBytes() + 1024L)
                        .orElseThrow(
                                () ->
                                        new FileRejectionException(
                                                HttpStatus.NOT_FOUND,
                                                "STORAGE_OBJECT_MISSING",
                                                "No se encontró el archivo en almacenamiento"));

        byte[] plainBytes =
                row.appEncrypted
                        ? envelopeCrypto.decrypt(storedBytes, fileId, row.bucket, row.objectKey)
                        : storedBytes;

        boolean isImage = row.mimeReal != null && row.mimeReal.startsWith("image/");
        if (isImage && width > 0) {
            plainBytes = imageSanitizer.resizeCleanImage(plainBytes, row.mimeReal, width);
        }

        String finalDisposition = ("inline".equals(disposition) && isImage) ? "inline" : "attachment";
        String safeDownloadName =
                fileId + "." + (row.extensionReal == null ? "bin" : row.extensionReal);

        if (!isPublicViewer) {
            AuthUserDto viewer = loadActiveUser(viewerId);
            recordAudit(
                    fileId,
                    viewerId,
                    viewer.rol(),
                    "DOWNLOAD_CONTENT",
                    clientIp,
                    userAgent,
                    "disp=" + finalDisposition + (width > 0 ? ",w=" + width : ""));
        }

        return new ServedFileContent(
                plainBytes,
                row.mimeReal == null ? "application/octet-stream" : row.mimeReal,
                safeDownloadName,
                finalDisposition,
                row.sensitive);
    }

    public void deleteFile(
            AuthUserDto actor, String clientIp, String userAgent, UUID fileId, String reason) {
        UUID actorId = parseUuid(actor.id());
        FileRow row = requireFileRow(fileId);
        if ("eliminado".equals(row.estado)) {
            return;
        }
        accessPolicy.assertCanDelete(actor, row.ownerId, row.sensitive, row.estado);

        cleanupQuarantine(row);
        if (row.objectKey != null) {
            storage.deleteObject(row.bucket, row.objectKey);
        }

        jdbc.update(
                """
                update public.archivo_seguro
                set estado = 'eliminado',
                    eliminado_en = now(),
                    eliminado_por = ?,
                    motivo_eliminacion = ?,
                    actualizado_en = now()
                where id_archivo = ?
                """,
                actorId,
                reason == null || reason.isBlank() ? "Eliminado por solicitud autorizada" : reason.strip(),
                fileId);
        recordAudit(fileId, actorId, actor.rol(), "DELETE", clientIp, userAgent, reason);
    }

    public QuotaDto getQuota(AuthUserDto user) {
        UUID userId = parseUuid(user.id());
        long used = currentUsedBytes(userId);
        long limit = properties.userQuotaBytes();
        return new QuotaDto(
                used,
                limit,
                Math.max(0L, limit - used),
                properties.maxImageBytes(),
                properties.maxDocumentBytes());
    }

    public List<AuditEntryDto> listAuditLogs(AuthUserDto admin, UUID fileId) {
        if (!Roles.isSuperAdmin(admin.rol())) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN,
                    "ADMIN_ONLY",
                    "Solo administradores pueden consultar el registro de auditoría");
        }
        return jdbc.query(
                """
                select id_auditoria, id_archivo, id_usuario, rol_usuario, accion, ip_origen, user_agent, detalle, creado_en
                from public.archivo_auditoria_acceso
                where id_archivo = ?
                order by id_auditoria desc
                limit 200
                """,
                (rs, n) ->
                        new AuditEntryDto(
                                rs.getLong(1),
                                rs.getObject(2, UUID.class),
                                rs.getObject(3, UUID.class),
                                rs.getString(4),
                                rs.getString(5),
                                rs.getString(6),
                                rs.getString(7),
                                rs.getString(8),
                                rs.getTimestamp(9).toInstant()),
                fileId);
    }

    public List<RejectedAttemptDto> listRejectedAttempts(AuthUserDto admin) {
        if (!Roles.isSuperAdmin(admin.rol())) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN,
                    "ADMIN_ONLY",
                    "Solo administradores pueden consultar los intentos rechazados");
        }
        return jdbc.query(
                """
                select id_intento, id_usuario, ip_origen, contexto, codigo_rechazo, detalle, mime_declarado, tamano_declarado_bytes, creado_en
                from public.archivo_intento_rechazado
                order by id_intento desc
                limit 200
                """,
                (rs, n) -> {
                    long rawSize = rs.getLong(8);
                    Long size = rs.wasNull() ? null : rawSize;
                    return new RejectedAttemptDto(
                            rs.getLong(1),
                            rs.getObject(2, UUID.class),
                            rs.getString(3),
                            rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            rs.getString(7),
                            size,
                            rs.getTimestamp(9).toInstant());
                });
    }

    /** Purga cuarentenas abandonadas (> 2h) y archivos sensibles vencidos según retención Ley 29733. */
    public int purgeExpiredFiles() {
        Instant now = clock.instant();
        List<FileRow> expired =
                jdbc.query(
                        """
                        select id_archivo, id_propietario, contexto, id_recurso, subtipo_documento,
                               bucket, clave_cuarentena, clave_objeto, sensible, cifrado_aplicacion,
                               estado, mime_real, extension_real, tamano_declarado_bytes, tamano_real_bytes,
                               sha256, ancho_px, alto_px, gps_latitud, gps_longitud, gps_capturado_en,
                               escaneo_av_estado, escaneo_av_motor, total_chunks, retencion_hasta, creado_en
                        from public.archivo_seguro
                        where (estado = 'pendiente' and creado_en < ?)
                           or (estado in ('limpio','rechazado') and retencion_hasta is not null and retencion_hasta <= ?)
                        limit 100
                        """,
                        (rs, n) -> mapRow(rs),
                        Timestamp.from(now.minus(2, ChronoUnit.HOURS)),
                        Timestamp.from(now));

        int purged = 0;
        for (FileRow row : expired) {
            cleanupQuarantine(row);
            if (row.objectKey != null) {
                storage.deleteObject(row.bucket, row.objectKey);
            }
            jdbc.update(
                    """
                    update public.archivo_seguro
                    set estado = 'eliminado',
                        eliminado_en = now(),
                        motivo_eliminacion = 'Purga automática por vencimiento de cuarentena o retención',
                        actualizado_en = now()
                    where id_archivo = ? and estado <> 'eliminado'
                    """,
                    row.id);
            recordAudit(
                    row.id,
                    row.ownerId,
                    "system",
                    "RETENTION_PURGE",
                    "127.0.0.1",
                    "retention-scheduler",
                    "Purga programada");
            purged++;
        }
        return purged;
    }

    private byte[] assembleQuarantineBytes(FileRow row) {
        if (row.quarantineKey != null && row.quarantineKey.endsWith("/raw.bin")) {
            return storage.getObjectBounded(
                            row.bucket, row.quarantineKey, properties.maxDocumentBytes() + 1L)
                    .orElseThrow(
                            () ->
                                    new FileRejectionException(
                                            HttpStatus.BAD_REQUEST,
                                            "UPLOAD_OBJECT_MISSING",
                                            "El archivo aún no fue subido al bucket de cuarentena"));
        }

        ByteArrayOutputStream assembled = new ByteArrayOutputStream();
        long ceiling = properties.maxDocumentBytes() + 1L;
        for (int i = 0; i < row.totalChunks; i++) {
            final int chunkNumber = i + 1;
            String partKey = row.quarantineKey + "/part-" + i + ".bin";
            byte[] part =
                    storage.getObjectBounded(row.bucket, partKey, properties.chunkSizeBytes() + 1L)
                            .orElseThrow(
                                    () ->
                                            new FileRejectionException(
                                                    HttpStatus.BAD_REQUEST,
                                                    "MISSING_CHUNK",
                                                    "Falta el fragmento " + chunkNumber + " de " + row.totalChunks));
            if (assembled.size() + part.length > ceiling) {
                throw new FileRejectionException(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "SIZE_LIMIT_EXCEEDED",
                        "El archivo ensamblado excede el tamaño máximo permitido");
            }
            assembled.writeBytes(part);
        }
        return assembled.toByteArray();
    }

    private void cleanupQuarantine(FileRow row) {
        if (row.quarantineKey == null || row.quarantineKey.isBlank()) {
            return;
        }
        if (row.quarantineKey.endsWith("/raw.bin")) {
            storage.deleteObject(row.bucket, row.quarantineKey);
            return;
        }
        for (int i = 0; i < row.totalChunks; i++) {
            storage.deleteObject(row.bucket, row.quarantineKey + "/part-" + i + ".bin");
        }
    }

    private void markRejected(FileRow row, FileRejectionException ex) {
        cleanupQuarantine(row);
        String avStatus =
                "ANTIVIRUS_INFECTED".equals(ex.rejectionCode())
                        ? "infectado"
                        : ("ANTIVIRUS_UNAVAILABLE".equals(ex.rejectionCode()) ? "error" : "pendiente");
        jdbc.update(
                """
                update public.archivo_seguro
                set estado = 'rechazado',
                    motivo_rechazo = ?,
                    escaneo_av_estado = ?,
                    escaneo_av_motor = ?,
                    escaneo_av_en = now(),
                    actualizado_en = now()
                where id_archivo = ? and estado = 'pendiente'
                """,
                ex.rejectionCode() + ": " + ex.getMessage(),
                avStatus,
                antivirusRouter.activeEngineName(),
                row.id);
    }

    private void recordRejection(
            UUID userId,
            String clientIp,
            String context,
            FileRejectionException ex,
            String declaredMime,
            Long declaredSizeBytes) {
        try {
            jdbc.update(
                    """
                    insert into public.archivo_intento_rechazado
                        (id_usuario, ip_origen, contexto, codigo_rechazo, detalle, mime_declarado, tamano_declarado_bytes)
                    values (?, ?, ?, ?, ?, ?, ?)
                    """,
                    userId,
                    clientIp == null || clientIp.isBlank() ? "unknown" : clientIp.trim(),
                    context,
                    ex.rejectionCode(),
                    ex.getMessage(),
                    declaredMime,
                    declaredSizeBytes);
        } catch (Exception ignored) {
            // Nunca ocultar el error real de rechazo si falla el logging auxiliar.
        }
    }

    private void recordAudit(
            UUID fileId,
            UUID userId,
            String userRole,
            String action,
            String ip,
            String userAgent,
            String detail) {
        jdbc.update(
                """
                insert into public.archivo_auditoria_acceso
                    (id_archivo, id_usuario, rol_usuario, accion, ip_origen, user_agent, detalle)
                values (?, ?, ?, ?, ?, ?, ?)
                """,
                fileId,
                userId,
                userRole == null ? "cliente" : userRole,
                action,
                ip == null ? "unknown" : ip,
                userAgent == null ? "" : userAgent.substring(0, Math.min(250, userAgent.length())),
                detail);
    }

    private long currentUsedBytes(UUID userId) {
        Long total =
                jdbc.queryForObject(
                        """
                        select coalesce(sum(coalesce(tamano_real_bytes, tamano_declarado_bytes)), 0)
                        from public.archivo_seguro
                        where id_propietario = ? and estado in ('pendiente', 'limpio')
                        """,
                        Long.class,
                        userId);
        return total == null ? 0L : total;
    }

    private FileRow requireFileRow(UUID fileId) {
        return jdbc.query(
                        """
                        select id_archivo, id_propietario, contexto, id_recurso, subtipo_documento,
                               bucket, clave_cuarentena, clave_objeto, sensible, cifrado_aplicacion,
                               estado, mime_real, extension_real, tamano_declarado_bytes, tamano_real_bytes,
                               sha256, ancho_px, alto_px, gps_latitud, gps_longitud, gps_capturado_en,
                               escaneo_av_estado, escaneo_av_motor, total_chunks, retencion_hasta, creado_en
                        from public.archivo_seguro
                        where id_archivo = ?
                        """,
                        (rs, n) -> mapRow(rs),
                        fileId)
                .stream()
                .findFirst()
                .orElseThrow(
                        () ->
                                new FileRejectionException(
                                        HttpStatus.NOT_FOUND, "FILE_NOT_FOUND", "Archivo no encontrado"));
    }

    private AuthUserDto loadActiveUser(UUID userId) {
        return jdbc.query(
                        """
                        select u.id_usuario, u.nombre, u.correo, u.telefono, r.nombre
                        from public.usuario u
                        join public.rol r on r.id_rol = u.id_rol
                        where u.id_usuario = ? and u.estado = 'A'
                        """,
                        (rs, n) ->
                                new AuthUserDto(
                                        rs.getObject(1, UUID.class).toString(),
                                        rs.getString(2),
                                        rs.getString(3),
                                        rs.getString(4),
                                        rs.getString(5)),
                        userId)
                .stream()
                .findFirst()
                .orElseThrow(
                        () ->
                                new FileRejectionException(
                                        HttpStatus.UNAUTHORIZED, "USER_INACTIVE", "Sesión no válida"));
    }

    private String signDownloadToken(
            UUID fileId, UUID viewerId, long expEpoch, String disposition) {
        return signMessage(fileId + ":" + viewerId + ":" + expEpoch + ":" + disposition);
    }

    private String signDownloadToken(
            UUID fileId,
            UUID viewerId,
            long expEpoch,
            String disposition,
            int width,
            String format) {
        if (width <= 0 && (format == null || format.isBlank())) {
            return signDownloadToken(fileId, viewerId, expEpoch, disposition);
        }
        StringBuilder message =
                new StringBuilder()
                        .append(fileId)
                        .append(':')
                        .append(viewerId)
                        .append(':')
                        .append(expEpoch)
                        .append(':')
                        .append(disposition);
        if (width > 0) {
            message.append(":w=").append(width);
        }
        if (format != null && !format.isBlank()) {
            message.append(":fmt=").append(format.trim().toLowerCase(Locale.ROOT));
        }
        return signMessage(message.toString());
    }

    private String signMessage(String message) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.signingSecretBytes(), "HmacSHA256"));
            byte[] sig = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
        } catch (Exception ex) {
            throw new IllegalStateException("No se pudo firmar la URL temporal", ex);
        }
    }

    private static void validateDeclaredFilename(String name) {
        if (name.contains("..") || name.contains("/") || name.contains("\\") || name.indexOf('\0') >= 0) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST,
                    "PATH_TRAVERSAL_ATTEMPT",
                    "El nombre del archivo contiene caracteres o rutas no permitidas");
        }
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "MISSING_EXTENSION",
                    "Indica un archivo con extensión permitida (.jpg, .png, .webp, .pdf o .docx)");
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        if (EXPLICIT_BLOCKED_EXTENSIONS.contains(ext)) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "BLOCKED_EXTENSION",
                    "Tipo de archivo bloqueado por seguridad (." + ext + ")");
        }
        if (AllowedFileType.fromExtension(ext) == null) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "UNSUPPORTED_EXTENSION",
                    "Solo se permiten imágenes JPG, PNG, WebP y documentos PDF o DOCX");
        }
    }

    private static AllowedFileType resolveDeclaredType(String name, String declaredMime) {
        int dot = name.lastIndexOf('.');
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        AllowedFileType byExt = AllowedFileType.fromExtension(ext);
        if (byExt == null) {
            throw new FileRejectionException(
                    HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "UNSUPPORTED_EXTENSION",
                    "Solo se permiten imágenes JPG, PNG, WebP y documentos PDF o DOCX");
        }
        if (declaredMime != null && !declaredMime.isBlank()) {
            String mime = declaredMime.trim().toLowerCase(Locale.ROOT);
            if (mime.contains("svg")
                    || mime.contains("html")
                    || mime.contains("javascript")
                    || mime.contains("ecmascript")
                    || mime.contains("msdownload")
                    || mime.contains("x-sh")
                    || mime.contains("macroenabled")) {
                throw new FileRejectionException(
                        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                        "BLOCKED_MIME_TYPE",
                        "El tipo MIME declarado está bloqueado por seguridad");
            }
        }
        return byExt;
    }

    private static String normalizeResourceId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = raw.trim();
        if (clean.length() > 100 || clean.contains("..") || clean.contains("/")) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "INVALID_RESOURCE_ID", "Identificador de recurso inválido");
        }
        return clean;
    }

    private static String sanitizeSubType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String clean = raw.trim().toLowerCase(Locale.ROOT);
        if (!clean.matches("[a-z0-9_-]{1,50}")) {
            throw new FileRejectionException(
                    HttpStatus.BAD_REQUEST, "INVALID_SUBTYPE", "Subtipo de documento inválido");
        }
        return clean;
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception ex) {
            return PaymentCrypto.hash(Base64.getEncoder().encodeToString(bytes));
        }
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw.trim());
        } catch (Exception ex) {
            throw new FileRejectionException(HttpStatus.BAD_REQUEST, "INVALID_UUID", "UUID inválido");
        }
    }

    private static FileMetadataDto toMetadataDto(FileRow row) {
        return new FileMetadataDto(
                row.id,
                row.context.name(),
                row.resourceId,
                row.subType,
                row.estado,
                row.mimeReal,
                row.extensionReal,
                row.realSizeBytes != null ? row.realSizeBytes : row.declaredSizeBytes,
                row.sha256,
                row.widthPx,
                row.heightPx,
                row.gpsLat,
                row.gpsLon,
                row.gpsCapturedAt,
                row.avStatus,
                row.avEngine,
                row.sensitive,
                row.retentionUntil,
                row.createdAt);
    }

    private static FileRow mapRow(ResultSet rs) throws SQLException {
        long realSizeVal = rs.getLong("tamano_real_bytes");
        Long realSize = rs.wasNull() ? null : realSizeVal;
        int wVal = rs.getInt("ancho_px");
        Integer w = rs.wasNull() ? null : wVal;
        int hVal = rs.getInt("alto_px");
        Integer h = rs.wasNull() ? null : hVal;
        double latVal = rs.getDouble("gps_latitud");
        Double lat = rs.wasNull() ? null : latVal;
        double lonVal = rs.getDouble("gps_longitud");
        Double lon = rs.wasNull() ? null : lonVal;
        Timestamp gpsTs = rs.getTimestamp("gps_capturado_en");
        Timestamp retTs = rs.getTimestamp("retencion_hasta");
        return new FileRow(
                rs.getObject("id_archivo", UUID.class),
                rs.getObject("id_propietario", UUID.class),
                FileContext.parse(rs.getString("contexto")),
                rs.getString("id_recurso"),
                rs.getString("subtipo_documento"),
                rs.getString("bucket"),
                rs.getString("clave_cuarentena"),
                rs.getString("clave_objeto"),
                rs.getBoolean("sensible"),
                rs.getBoolean("cifrado_aplicacion"),
                rs.getString("estado"),
                rs.getString("mime_real"),
                rs.getString("extension_real"),
                rs.getLong("tamano_declarado_bytes"),
                realSize,
                rs.getString("sha256"),
                w,
                h,
                lat,
                lon,
                gpsTs != null ? gpsTs.toInstant() : null,
                rs.getString("escaneo_av_estado"),
                rs.getString("escaneo_av_motor"),
                rs.getInt("total_chunks"),
                retTs != null ? retTs.toInstant() : null,
                rs.getTimestamp("creado_en").toInstant());
    }

    private record FileRow(
            UUID id,
            UUID ownerId,
            FileContext context,
            String resourceId,
            String subType,
            String bucket,
            String quarantineKey,
            String objectKey,
            boolean sensitive,
            boolean appEncrypted,
            String estado,
            String mimeReal,
            String extensionReal,
            long declaredSizeBytes,
            Long realSizeBytes,
            String sha256,
            Integer widthPx,
            Integer heightPx,
            Double gpsLat,
            Double gpsLon,
            Instant gpsCapturedAt,
            String avStatus,
            String avEngine,
            int totalChunks,
            Instant retentionUntil,
            Instant createdAt) {}
}
