package pe.canchero.backend.service.verification;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.MailService;
import pe.canchero.backend.service.PaymentCrypto;
import pe.canchero.backend.service.Roles;
import pe.canchero.backend.service.files.FileDomainModels.SignedUrlResponse;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.service.verification.VerificationModels.AdminDetailDto;
import pe.canchero.backend.service.verification.VerificationModels.AdminReviewUpdateRequest;
import pe.canchero.backend.service.verification.VerificationModels.DecisionHistoryDto;
import pe.canchero.backend.service.verification.VerificationModels.IdentityLookupResponse;
import pe.canchero.backend.service.verification.VerificationModels.OwnerVerificationDto;
import pe.canchero.backend.service.verification.VerificationModels.SaveDraftRequest;
import pe.canchero.backend.service.verification.VerificationModels.SendOtpResponse;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Orquestador anti-fraude de 5 capas para registro y verificación de dueños de sedes (Fase 3).
 */
@Service
public class OwnerVerificationService {

    private static final class OtpRejectedException extends ResponseStatusException {
        OtpRejectedException() { super(HttpStatus.UNPROCESSABLE_ENTITY, "El código ingresado no es correcto"); }
    }

    private static final String AFFIDAVIT_VERSION = "BORRADOR-LEGAL-V1-PENDIENTE-ABOGADO";
    private static final Set<String> VALID_LOCAL_DOC_TYPES =
            Set.of("LICENCIA_MUNICIPAL", "TITULO_SUNARP", "CONTRATO_ALQUILER", "PODER_NOTARIAL");
    private static final Set<String> VALID_PAYOUT_METHODS = Set.of("CUENTA_BANCARIA", "YAPE");
    private static final Set<String> VALID_VIDEOCALL_STATES =
            Set.of("PENDIENTE", "AGENDADA", "COMPLETADA", "NO_ASISTIO");
    private static final Set<String> VALID_VISIT_STATES =
            Set.of("NO_PROGRAMADA", "PENDIENTE", "APROBADA", "OBSERVADA");

    private final JdbcTemplate jdbc;
    private final IdentityRegistryClient identityClient;
    private final SecureFileService secureFileService;
    private final MailService mailService;
    private final int gpsToleranceMeters;
    private final int reverificationDays;
    private final int newVenueHoldDays;
    private final int newVenueDailyCap;
    private final boolean otpDevEcho;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public OwnerVerificationService(
            JdbcTemplate jdbc,
            IdentityRegistryClient identityClient,
            SecureFileService secureFileService,
            MailService mailService,
            @Value("${OWNER_GPS_TOLERANCE_METERS:250}") int gpsToleranceMeters,
            @Value("${OWNER_REVERIFICATION_DAYS:365}") int reverificationDays,
            @Value("${OWNER_NEW_VENUE_HOLD_DAYS:7}") int newVenueHoldDays,
            @Value("${OWNER_NEW_VENUE_DAILY_CAP:5}") int newVenueDailyCap,
            @Value("${OWNER_OTP_DEV_ECHO:false}") boolean otpDevEcho) {
        this(
                jdbc,
                identityClient,
                secureFileService,
                mailService,
                gpsToleranceMeters,
                reverificationDays,
                newVenueHoldDays,
                newVenueDailyCap,
                otpDevEcho,
                Clock.systemUTC());
    }

    public OwnerVerificationService(
            JdbcTemplate jdbc,
            IdentityRegistryClient identityClient,
            SecureFileService secureFileService,
            MailService mailService,
            int gpsToleranceMeters,
            int reverificationDays,
            int newVenueHoldDays,
            int newVenueDailyCap,
            boolean otpDevEcho,
            Clock clock) {
        this.jdbc = jdbc;
        this.identityClient = identityClient;
        this.secureFileService = secureFileService;
        this.mailService = mailService;
        this.gpsToleranceMeters = Math.max(50, gpsToleranceMeters);
        this.reverificationDays = Math.max(30, reverificationDays);
        this.newVenueHoldDays = Math.max(1, newVenueHoldDays);
        this.newVenueDailyCap = Math.max(1, newVenueDailyCap);
        this.otpDevEcho = otpDevEcho;
        this.clock = clock;
    }

    @Transactional
    public OwnerVerificationDto getOrCreateActiveDraft(AuthUserDto user, String ip) {
        UUID userId = parseUuid(user.id());
        var existing =
                jdbc.query(
                        selectSql()
                                + """
                                where id_usuario = ? and estado in ('BORRADOR', 'EN_REVISION', 'SUSPENDIDA', 'RECHAZADA')
                                order by actualizado_en desc
                                limit 1
                                """,
                        this::mapRow,
                        userId);
        if (!existing.isEmpty()) {
            return existing.getFirst();
        }

        UUID appId = UUID.randomUUID();
        String photoCode = generateUniqueCode();
        jdbc.update(
                """
                insert into public.verificacion_dueno_solicitud (
                    id_solicitud, id_usuario, estado, paso_actual, codigo_foto_unico,
                    telefono_contacto, correo_contacto
                ) values (?, ?, 'BORRADOR', 0, ?, ?, ?)
                """,
                appId,
                userId,
                photoCode,
                user.telefono(),
                user.email());

        logHistory(appId, userId, user.rol(), "CREAR_BORRADOR", null, "BORRADOR", "Inicio de solicitud", ip);
        return requireById(appId);
    }

    public List<OwnerVerificationDto> listMyApplications(AuthUserDto user) {
        UUID userId = parseUuid(user.id());
        return jdbc.query(
                selectSql() + " where id_usuario = ? order by actualizado_en desc",
                this::mapRow,
                userId);
    }

    @Transactional
    public OwnerVerificationDto saveDraft(
            AuthUserDto user, String ip, UUID appId, SaveDraftRequest req) {
        UUID userId = parseUuid(user.id());
        OwnerVerificationDto current = requireOwned(appId, userId);
        if (!"BORRADOR".equals(current.status()) && !"RECHAZADA".equals(current.status())) {
            throw error(
                    HttpStatus.CONFLICT,
                    "Solo puedes editar la solicitud cuando está en borrador o fue observada para corrección");
        }

        String tipoTitular =
                req.tipoTitular() == null || req.tipoTitular().isBlank()
                        ? current.tipoTitular()
                        : req.tipoTitular().trim().toUpperCase(Locale.ROOT);
        if (!"PERSONA_NATURAL".equals(tipoTitular) && !"EMPRESA".equals(tipoTitular)) {
            throw error(HttpStatus.BAD_REQUEST, "Tipo de titular inválido");
        }

        String tipoDocLocal = cleanOrKeep(req.tipoDocumentoLocal(), current.tipoDocumentoLocal());
        if (tipoDocLocal != null) {
            String upper = tipoDocLocal.toUpperCase(Locale.ROOT);
            if (upper.contains("RECIBO") || upper.contains("LUZ") || upper.contains("AGUA")) {
                throw error(
                        HttpStatus.BAD_REQUEST,
                        "Los recibos de luz o agua no son prueba suficiente del local. Sube licencia municipal, título SUNARP, contrato vigente o poder notarial");
            }
            if (!VALID_LOCAL_DOC_TYPES.contains(upper)) {
                throw error(HttpStatus.BAD_REQUEST, "Tipo de documento del local inválido");
            }
            tipoDocLocal = upper;
        }

        String payoutMethod = cleanOrKeep(req.metodoCobro(), current.metodoCobro());
        if (payoutMethod != null) {
            payoutMethod = payoutMethod.toUpperCase(Locale.ROOT);
            if (!VALID_PAYOUT_METHODS.contains(payoutMethod)) {
                throw error(HttpStatus.BAD_REQUEST, "Método de cobro inválido (CUENTA_BANCARIA o YAPE)");
            }
        }

        UUID dniFrente = validateCleanOwnedFile(userId, req.archivoDniFrente(), current.archivoDniFrente());
        UUID dniReverso = validateCleanOwnedFile(userId, req.archivoDniReverso(), current.archivoDniReverso());
        UUID selfieDni = validateCleanOwnedFile(userId, req.archivoSelfieDni(), current.archivoSelfieDni());
        UUID docLocal = validateCleanOwnedFile(userId, req.archivoDocumentoLocal(), current.archivoDocumentoLocal());
        UUID fotoCodigo = validateCleanOwnedFile(userId, req.archivoFotoConCodigo(), current.archivoFotoConCodigo());
        UUID fotoGps = validateCleanOwnedFile(userId, req.archivoFotoCanchaGps(), current.archivoFotoCanchaGps());

        String dni = cleanDigits(req.dni(), current.dni());
        String nombres = cleanOrKeep(req.nombresCompletos(), current.nombresCompletos());
        String ruc = cleanDigits(req.ruc(), current.ruc());
        String razonSocial = cleanOrKeep(req.razonSocial(), current.razonSocial());
        String actividad = cleanOrKeep(req.rucActividadEconomica(), current.rucActividadEconomica());
        String telefono = cleanOrKeep(req.telefonoContacto(), current.telefonoContacto());
        String correo = cleanOrKeep(req.correoContacto(), current.correoContacto());

        boolean phoneVerified =
                current.telefonoVerificado()
                        && Objects.equals(normalizePhone(telefono), normalizePhone(current.telefonoContacto()));
        boolean emailVerified =
                current.correoVerificado()
                        && Objects.equals(
                                Objects.toString(correo, "").trim().toLowerCase(Locale.ROOT),
                                Objects.toString(current.correoContacto(), "").trim().toLowerCase(Locale.ROOT));

        String nombreSede = cleanOrKeep(req.nombreSede(), current.nombreSede());
        String direccion = cleanOrKeep(req.direccionDeclarada(), current.direccionDeclarada());
        String distrito = cleanOrKeep(req.distritoDeclarado(), current.distritoDeclarado());
        String dirNorm = VerificationModels.normalizeAddress(direccion, distrito);
        Double lat = req.latitudDeclarada() != null ? req.latitudDeclarada() : current.latitudDeclarada();
        Double lon = req.longitudDeclarada() != null ? req.longitudDeclarada() : current.longitudDeclarada();
        String mapsUrl = cleanOrKeep(req.googleMapsUrl(), current.googleMapsUrl());

        Integer gpsDistance = null;
        Boolean gpsOk = null;
        if (fotoGps != null && lat != null && lon != null) {
            var gpsCoords = readFileGps(fotoGps);
            if (gpsCoords != null) {
                gpsDistance = VerificationModels.haversineMeters(lat, lon, gpsCoords[0], gpsCoords[1]);
                gpsOk = gpsDistance <= gpsToleranceMeters;
            }
        }

        String banco = cleanOrKeep(req.bancoNombre(), current.bancoNombre());
        String yapePhone = cleanOrKeep(req.yapeTelefono(), current.yapeTelefono());
        String holderName = cleanOrKeep(req.titularCobroNombre(), current.titularCobroNombre());
        String holderDoc = cleanDigits(req.titularCobroDocumento(), current.titularCobroDocumento());

        String rawAcct = req.cuentaOCciRaw() == null ? null : req.cuentaOCciRaw().trim();
        String acctMasked =
                rawAcct != null && !rawAcct.isBlank()
                        ? VerificationModels.maskAccount(rawAcct)
                        : current.cuentaMasked();
        String acctHash =
                rawAcct != null && !rawAcct.isBlank()
                        ? PaymentCrypto.hash(rawAcct)
                        : jdbc.queryForObject(
                                "select cuenta_o_cci_hash from public.verificacion_dueno_solicitud where id_solicitud=?",
                                String.class,
                                appId);

        boolean holderMatches =
                VerificationModels.holderMatchesIdentity(
                        tipoTitular, dni, nombres, ruc, razonSocial, holderDoc, holderName);

        boolean affidavit =
                req.declaracionJuradaAceptada() != null
                        ? req.declaracionJuradaAceptada()
                        : current.declaracionJuradaAceptada();
        Timestamp affidavitTs =
                affidavit
                        ? Timestamp.from(
                                current.declaracionJuradaAceptadaEn() != null
                                        ? current.declaracionJuradaAceptadaEn()
                                        : clock.instant())
                        : null;

        int nextStep =
                req.currentStep() != null
                        ? Math.max(0, Math.min(5, req.currentStep()))
                        : current.currentStep();

        String newStatus = "RECHAZADA".equals(current.status()) ? "BORRADOR" : current.status();
        Timestamp videoTs = req.videollamadaFecha() != null ? Timestamp.from(req.videollamadaFecha()) : null;
        String nextVideoState =
                videoTs != null && "PENDIENTE".equals(current.videollamadaEstado())
                        ? "AGENDADA"
                        : current.videollamadaEstado();

        jdbc.update(
                """
                update public.verificacion_dueno_solicitud
                set estado = ?,
                    paso_actual = ?,
                    tipo_titular = ?,
                    dni = ?,
                    nombres_completos = ?,
                    ruc = ?,
                    razon_social = ?,
                    ruc_actividad_economica = ?,
                    telefono_contacto = ?,
                    telefono_verificado = ?,
                    correo_contacto = ?,
                    correo_verificado = ?,
                    archivo_dni_frente = ?,
                    archivo_dni_reverso = ?,
                    archivo_selfie_dni = ?,
                    tipo_documento_local = ?,
                    archivo_documento_local = ?,
                    nombre_sede = ?,
                    direccion_declarada = ?,
                    direccion_normalizada = ?,
                    distrito_declarado = ?,
                    latitud_declarada = ?,
                    longitud_declarada = ?,
                    google_maps_url = ?,
                    archivo_foto_con_codigo = ?,
                    archivo_foto_cancha_gps = ?,
                    gps_distancia_metros = ?,
                    gps_dentro_tolerancia = ?,
                    videollamada_fecha = coalesce(?, videollamada_fecha),
                    videollamada_estado = ?,
                    metodo_cobro = ?,
                    banco_nombre = ?,
                    cuenta_o_cci_enmascarada = ?,
                    cuenta_o_cci_hash = ?,
                    yape_telefono = ?,
                    titular_cobro_nombre = ?,
                    titular_cobro_documento = ?,
                    titular_coincide = ?,
                    declaracion_jurada_aceptada = ?,
                    declaracion_jurada_version = ?,
                    declaracion_jurada_aceptada_en = ?,
                    declaracion_jurada_ip = ?,
                    actualizado_en = now()
                where id_solicitud = ?
                """,
                newStatus,
                nextStep,
                tipoTitular,
                dni,
                nombres,
                ruc,
                razonSocial,
                actividad,
                telefono,
                phoneVerified,
                correo,
                emailVerified,
                dniFrente,
                dniReverso,
                selfieDni,
                tipoDocLocal,
                docLocal,
                nombreSede,
                direccion,
                dirNorm,
                distrito,
                lat,
                lon,
                mapsUrl,
                fotoCodigo,
                fotoGps,
                gpsDistance,
                gpsOk,
                videoTs,
                nextVideoState,
                payoutMethod,
                banco,
                acctMasked,
                acctHash,
                yapePhone,
                holderName,
                holderDoc,
                holderMatches,
                affidavit,
                affidavit ? AFFIDAVIT_VERSION : null,
                affidavitTs,
                affidavit ? ip : null,
                appId);

        if ("RECHAZADA".equals(current.status())) {
            logHistory(appId, userId, user.rol(), "REABRIR_BORRADOR", "RECHAZADA", "BORRADOR", "Edición tras rechazo", ip);
        }
        return requireById(appId);
    }

    @Transactional
    public SendOtpResponse sendContactOtp(
            AuthUserDto user, UUID appId, String channelRaw, String destination) {
        UUID userId = parseUuid(user.id());
        OwnerVerificationDto current = requireOwned(appId, userId);
        String channel = channelRaw == null ? "" : channelRaw.trim().toUpperCase(Locale.ROOT);
        if (!"PHONE".equals(channel) && !"EMAIL".equals(channel)) {
            throw error(HttpStatus.BAD_REQUEST, "Canal de verificación inválido (PHONE o EMAIL)");
        }
        String dest = destination == null ? "" : destination.trim();
        if ("PHONE".equals(channel)) {
            String digits = dest.replaceAll("\\D", "");
            if (digits.length() < 9 || digits.length() > 15) {
                throw error(HttpStatus.BAD_REQUEST, "Ingresa un número de celular válido");
            }
            dest = digits;
        } else if (!dest.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw error(HttpStatus.BAD_REQUEST, "Ingresa un correo electrónico válido");
        }

        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        Instant expiresAt = clock.instant().plus(10, ChronoUnit.MINUTES);
        jdbc.update(
                """
                insert into public.verificacion_codigo_contacto
                    (id_solicitud, id_usuario, canal, destino, codigo_hash, expira_en)
                values (?, ?, ?, ?, ?, ?)
                """,
                current.id(),
                userId,
                channel,
                dest,
                PaymentCrypto.hash(channel + ":" + dest + ":" + code),
                Timestamp.from(expiresAt));

        if ("EMAIL".equals(channel)) {
            mailService.send(
                    dest,
                    "Canchero — Código de verificación de dueño",
                    "Tu código de verificación es: " + code + " (válido por 10 minutos).");
        }

        String masked =
                "PHONE".equals(channel)
                        ? ("***" + dest.substring(Math.max(0, dest.length() - 4)))
                        : dest.replaceAll("(^[^@]{1,2})[^@]*(@.*$)", "$1***$2");
        String notice =
                "PHONE".equals(channel)
                        ? "Código generado. En producción se enviará por WhatsApp/SMS al configurar Twilio o Meta Cloud API."
                        : "Código enviado al correo indicado (válido por 10 minutos).";
        return new SendOtpResponse(true, channel, masked, expiresAt, otpDevEcho ? code : null, notice);
    }

    @Transactional(noRollbackFor = OtpRejectedException.class)
    public OwnerVerificationDto verifyContactOtp(
            AuthUserDto user, UUID appId, String channelRaw, String codeRaw) {
        UUID userId = parseUuid(user.id());
        OwnerVerificationDto current = requireOwned(appId, userId);
        String channel = channelRaw == null ? "" : channelRaw.trim().toUpperCase(Locale.ROOT);
        String code = codeRaw == null ? "" : codeRaw.trim();
        if ((!"PHONE".equals(channel) && !"EMAIL".equals(channel)) || !code.matches("^\\d{6}$")) {
            throw error(HttpStatus.BAD_REQUEST, "Código OTP inválido (6 dígitos)");
        }

        var rows =
                jdbc.queryForList(
                        """
                        select id_codigo, destino, codigo_hash, intentos, expira_en, verificado_en
                        from public.verificacion_codigo_contacto
                        where id_solicitud = ? and canal = ?
                        order by creado_en desc
                        limit 1 for update
                        """,
                        current.id(),
                        channel);
        if (rows.isEmpty()) {
            throw error(HttpStatus.NOT_FOUND, "Primero solicita un código de verificación");
        }
        var row = rows.getFirst();
        if (row.get("verificado_en") != null) {
            return current;
        }
        Instant expira = ((Timestamp) row.get("expira_en")).toInstant();
        int intentos = ((Number) row.get("intentos")).intValue();
        if (!expira.isAfter(clock.instant())) {
            throw error(HttpStatus.GONE, "El código expiró. Solicita uno nuevo");
        }
        if (intentos >= 5) {
            throw error(HttpStatus.TOO_MANY_REQUESTS, "Demasiados intentos fallidos. Solicita un código nuevo");
        }

        UUID otpId = (UUID) row.get("id_codigo");
        String dest = String.valueOf(row.get("destino"));
        String expectedHash = String.valueOf(row.get("codigo_hash"));
        String actualHash = PaymentCrypto.hash(channel + ":" + dest + ":" + code);
        if (!expectedHash.equals(actualHash)) {
            jdbc.update(
                    "update public.verificacion_codigo_contacto set intentos = intentos + 1 where id_codigo = ?",
                    otpId);
            throw new OtpRejectedException();
        }

        jdbc.update(
                "update public.verificacion_codigo_contacto set verificado_en = now() where id_codigo = ?",
                otpId);
        if ("PHONE".equals(channel)) {
            jdbc.update(
                    "update public.verificacion_dueno_solicitud set telefono_contacto = ?, telefono_verificado = true, actualizado_en = now() where id_solicitud = ?",
                    dest,
                    current.id());
        } else {
            jdbc.update(
                    "update public.verificacion_dueno_solicitud set correo_contacto = ?, correo_verificado = true, actualizado_en = now() where id_solicitud = ?",
                    dest,
                    current.id());
        }
        return requireById(current.id());
    }

    @Transactional
    public IdentityLookupResponse lookupIdentity(AuthUserDto user, String ip, UUID appId) {
        UUID userId = parseUuid(user.id());
        OwnerVerificationDto current = requireOwned(appId, userId);
        var res =
                identityClient.lookup(
                        current.tipoTitular(), current.dni(), current.nombresCompletos(), current.ruc());

        if (res.configured() && "VERIFIED".equals(res.status())) {
            jdbc.update(
                    """
                    update public.verificacion_dueno_solicitud
                    set reniec_validado = coalesce(?, reniec_validado),
                        sunat_validado = coalesce(?, sunat_validado),
                        ruc_estado_sunat = coalesce(?, ruc_estado_sunat),
                        ruc_condicion_sunat = coalesce(?, ruc_condicion_sunat),
                        ruc_actividad_economica = coalesce(?, ruc_actividad_economica),
                        actualizado_en = now()
                    where id_solicitud = ?
                    """,
                    res.reniecMatch(),
                    res.sunatActiveHabido(),
                    res.sunatEstado(),
                    res.sunatCondicion(),
                    res.sunatActividad(),
                    appId);
        }

        logHistory(
                appId,
                userId,
                user.rol(),
                "CONSULTA_IDENTIDAD",
                current.status(),
                current.status(),
                "provider=" + res.provider() + ",status=" + res.status(),
                ip);
        return res;
    }

    @Transactional
    public OwnerVerificationDto submitForReview(AuthUserDto user, String ip, UUID appId) {
        UUID userId = parseUuid(user.id());
        OwnerVerificationDto app = requireOwned(appId, userId);
        if (!"BORRADOR".equals(app.status())) {
            throw error(HttpStatus.CONFLICT, "La solicitud ya fue enviada o está en revisión");
        }

        validateRequiredLayersForSubmission(app);

        String dirNorm = VerificationModels.normalizeAddress(app.direccionDeclarada(), app.distritoDeclarado());
        if (dirNorm == null) {
            throw error(HttpStatus.BAD_REQUEST, "Completa la dirección y distrito de la sede");
        }

        // Regla anti-fraude: Una dirección, un dueño. Si existe otra solicitud/sede con la misma dirección, ambas quedan suspendidas en disputa.
        var conflictingApps =
                jdbc.queryForList(
                        """
                        select id_solicitud, id_sede from public.verificacion_dueno_solicitud
                        where id_usuario <> ?
                          and direccion_normalizada = ?
                          and estado in ('EN_REVISION', 'VERIFICADA', 'SUSPENDIDA')
                        """,
                        userId,
                        dirNorm);
        var conflictingVenues =
                jdbc.queryForList(
                        """
                        select id_sede from public.sede
                        where id_dueno <> ?
                          and direccion_normalizada = ?
                          and estado = 'A'
                        """,
                        Integer.class,
                        userId,
                        dirNorm);

        if (!conflictingApps.isEmpty() || !conflictingVenues.isEmpty()) {
            jdbc.update(
                    """
                    update public.verificacion_dueno_solicitud
                    set estado = 'SUSPENDIDA',
                        en_disputa_direccion = true,
                        motivo_decision = 'Disputa: esta dirección ya fue reclamada por otro titular',
                        actualizado_en = now()
                    where id_solicitud = ?
                    """,
                    appId);
            for (var c : conflictingApps) {
                UUID otherId = (UUID) c.get("id_solicitud");
                jdbc.update(
                        """
                        update public.verificacion_dueno_solicitud
                        set estado = 'SUSPENDIDA',
                            en_disputa_direccion = true,
                            motivo_decision = 'Suspendida por disputa de dirección con otra solicitud',
                            actualizado_en = now()
                        where id_solicitud = ?
                        """,
                        otherId);
                logHistory(
                        otherId,
                        userId,
                        user.rol(),
                        "DISPUTA_DIRECCION",
                        null,
                        "SUSPENDIDA",
                        "Disputa activada por segunda reclamación sobre la misma dirección",
                        ip);
            }
            for (Integer vid : conflictingVenues) {
                jdbc.update(
                        "update public.sede set estado = 'S', estado_verificacion = 'SUSPENDIDA', fecmod = now(), usmod = 'ANTIFRAUD' where id_sede = ?",
                        vid);
            }
            if (app.venueId() != null) {
                jdbc.update(
                        "update public.sede set estado = 'S', estado_verificacion = 'SUSPENDIDA', fecmod = now(), usmod = 'ANTIFRAUD' where id_sede = ?",
                        app.venueId());
            }
            logHistory(
                    appId,
                    userId,
                    user.rol(),
                    "DISPUTA_DIRECCION",
                    "BORRADOR",
                    "SUSPENDIDA",
                    "Dirección en disputa con otro propietario",
                    ip);
            return requireById(appId);
        }

        jdbc.update(
                """
                update public.verificacion_dueno_solicitud
                set estado = 'EN_REVISION',
                    en_disputa_direccion = false,
                    motivo_decision = null,
                    actualizado_en = now()
                where id_solicitud = ?
                """,
                appId);
        logHistory(appId, userId, user.rol(), "ENVIAR_REVISION", "BORRADOR", "EN_REVISION", "Solicitud enviada a revisión", ip);
        return requireById(appId);
    }

    // ==================== PANEL DE ADMINISTRACIÓN ====================

    public List<OwnerVerificationDto> listAdminQueue(AuthUserDto admin, String statusFilter) {
        requireAdmin(admin);
        if (statusFilter != null && !statusFilter.isBlank() && !"ALL".equalsIgnoreCase(statusFilter)) {
            return jdbc.query(
                    selectSql() + " where estado = ? order by en_disputa_direccion desc, actualizado_en desc limit 200",
                    this::mapRow,
                    statusFilter.trim().toUpperCase(Locale.ROOT));
        }
        return jdbc.query(
                selectSql() + " order by en_disputa_direccion desc, actualizado_en desc limit 200",
                this::mapRow);
    }

    public AdminDetailDto getAdminDetail(AuthUserDto admin, UUID appId) {
        requireAdmin(admin);
        OwnerVerificationDto app = requireById(appId);
        List<DecisionHistoryDto> history =
                jdbc.query(
                        """
                        select id_historial, id_solicitud, id_actor, rol_actor, accion,
                               estado_anterior, estado_nuevo, motivo, creado_en
                        from public.verificacion_dueno_historial
                        where id_solicitud = ?
                        order by id_historial desc
                        limit 100
                        """,
                        (rs, n) ->
                                new DecisionHistoryDto(
                                        rs.getLong(1),
                                        rs.getObject(2, UUID.class),
                                        rs.getObject(3, UUID.class),
                                        rs.getString(4),
                                        rs.getString(5),
                                        rs.getString(6),
                                        rs.getString(7),
                                        rs.getString(8),
                                        rs.getTimestamp(9).toInstant()),
                        appId);
        return new AdminDetailDto(app, history);
    }

    @Transactional
    public OwnerVerificationDto updateAdminReview(
            AuthUserDto admin, String ip, UUID appId, AdminReviewUpdateRequest req) {
        requireAdmin(admin);
        UUID adminId = parseUuid(admin.id());
        OwnerVerificationDto current = requireById(appId);

        String videoState =
                req.videollamadaEstado() == null || req.videollamadaEstado().isBlank()
                        ? current.videollamadaEstado()
                        : req.videollamadaEstado().trim().toUpperCase(Locale.ROOT);
        if (!VALID_VIDEOCALL_STATES.contains(videoState)) {
            throw error(HttpStatus.BAD_REQUEST, "Estado de videollamada inválido");
        }
        String visitState =
                req.visitaPresencialEstado() == null || req.visitaPresencialEstado().isBlank()
                        ? current.visitaPresencialEstado()
                        : req.visitaPresencialEstado().trim().toUpperCase(Locale.ROOT);
        if (!VALID_VISIT_STATES.contains(visitState)) {
            throw error(HttpStatus.BAD_REQUEST, "Estado de visita presencial inválido");
        }

        boolean c1 = req.checklistCapa1Identidad() != null ? req.checklistCapa1Identidad() : current.checklistCapa1Identidad();
        boolean c2 = req.checklistCapa2Local() != null ? req.checklistCapa2Local() : current.checklistCapa2Local();
        boolean c3 = req.checklistCapa3Cancha() != null ? req.checklistCapa3Cancha() : current.checklistCapa3Cancha();
        boolean c4 = req.checklistCapa4Cobro() != null ? req.checklistCapa4Cobro() : current.checklistCapa4Cobro();
        boolean c5 = req.checklistCapa5Jurada() != null ? req.checklistCapa5Jurada() : current.checklistCapa5Jurada();

        boolean manualSunatOk =
                Boolean.TRUE.equals(req.rucEstadoActivoHabidoManual()) ? true : current.sunatValidado();

        jdbc.update(
                """
                update public.verificacion_dueno_solicitud
                set checklist_capa1_identidad = ?,
                    checklist_capa2_local = ?,
                    checklist_capa3_cancha = ?,
                    checklist_capa4_cobro = ?,
                    checklist_capa5_jurada = ?,
                    videollamada_fecha = coalesce(?, videollamada_fecha),
                    videollamada_enlace = coalesce(?, videollamada_enlace),
                    videollamada_estado = ?,
                    visita_presencial_estado = ?,
                    visita_presencial_notas = coalesce(?, visita_presencial_notas),
                    sunat_validado = ?,
                    actualizado_en = now()
                where id_solicitud = ?
                """,
                c1,
                c2,
                c3,
                c4,
                c5,
                req.videollamadaFecha() != null ? Timestamp.from(req.videollamadaFecha()) : null,
                cleanOrKeep(req.videollamadaEnlace(), null),
                videoState,
                visitState,
                cleanOrKeep(req.visitaPresencialNotas(), null),
                manualSunatOk,
                appId);

        logHistory(
                appId,
                adminId,
                admin.rol(),
                "ACTUALIZAR_CHECKLIST",
                current.status(),
                current.status(),
                "video=" + videoState + ",visita=" + visitState,
                ip);
        return requireById(appId);
    }

    @Transactional
    public OwnerVerificationDto approveApplication(
            AuthUserDto admin, String ip, UUID appId, String reason, boolean resolveDispute) {
        requireAdmin(admin);
        UUID adminId = parseUuid(admin.id());
        OwnerVerificationDto app = requireById(appId);

        if (!app.checklistCapa1Identidad()
                || !app.checklistCapa2Local()
                || !app.checklistCapa3Cancha()
                || !app.checklistCapa4Cobro()
                || !app.checklistCapa5Jurada()) {
            throw error(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "Completa y marca los 5 checks del checklist anti-fraude antes de aprobar");
        }
        if (!"COMPLETADA".equals(app.videollamadaEstado())) {
            throw error(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "La videollamada de recorrido en vivo (3 a 5 min) debe figurar como COMPLETADA antes de aprobar");
        }
        if (!app.titularCoincide()) {
            throw error(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "La cuenta bancaria o Yape debe pertenecer al mismo titular o empresa verificada");
        }
        if (!app.declaracionJuradaAceptada()) {
            throw error(HttpStatus.UNPROCESSABLE_ENTITY, "Falta la declaración jurada aceptada por el dueño");
        }
        if (app.enDisputaDireccion() && !resolveDispute) {
            throw error(
                    HttpStatus.CONFLICT,
                    "La solicitud tiene una disputa de dirección activa. Marca resolución de disputa explícita para continuar");
        }

        int venueId = createOrActivateVerifiedVenue(app, adminId);
        promoteCustomerToOwner(app.userId());

        Instant now = clock.instant();
        Instant nextReverify = now.plus(reverificationDays, ChronoUnit.DAYS);
        jdbc.update(
                """
                update public.verificacion_dueno_solicitud
                set estado = 'VERIFICADA',
                    id_sede = ?,
                    en_disputa_direccion = false,
                    motivo_decision = ?,
                    revisado_por = ?,
                    revisado_en = ?,
                    proxima_reverificacion_en = ?,
                    actualizado_en = now()
                where id_solicitud = ?
                """,
                venueId,
                reason == null || reason.isBlank() ? "Verificación de 5 capas aprobada" : reason.strip(),
                adminId,
                Timestamp.from(now),
                Timestamp.from(nextReverify),
                appId);

        logHistory(
                appId,
                adminId,
                admin.rol(),
                "APROBAR",
                app.status(),
                "VERIFICADA",
                reason == null || reason.isBlank() ? "Aprobación de sede #" + venueId : reason.strip(),
                ip);
        return requireById(appId);
    }

    @Transactional
    public OwnerVerificationDto rejectApplication(
            AuthUserDto admin, String ip, UUID appId, String reason) {
        requireAdmin(admin);
        if (reason == null || reason.strip().length() < 10) {
            throw error(HttpStatus.BAD_REQUEST, "Indica un motivo de rechazo claro (mínimo 10 caracteres)");
        }
        UUID adminId = parseUuid(admin.id());
        OwnerVerificationDto app = requireById(appId);
        jdbc.update(
                """
                update public.verificacion_dueno_solicitud
                set estado = 'RECHAZADA',
                    motivo_decision = ?,
                    revisado_por = ?,
                    revisado_en = now(),
                    actualizado_en = now()
                where id_solicitud = ?
                """,
                reason.strip(),
                adminId,
                appId);
        logHistory(appId, adminId, admin.rol(), "RECHAZAR", app.status(), "RECHAZADA", reason.strip(), ip);
        return requireById(appId);
    }

    @Transactional
    public OwnerVerificationDto suspendApplication(
            AuthUserDto admin, String ip, UUID appId, String reason) {
        requireAdmin(admin);
        if (reason == null || reason.strip().length() < 10) {
            throw error(HttpStatus.BAD_REQUEST, "Indica un motivo de suspensión (mínimo 10 caracteres)");
        }
        UUID adminId = parseUuid(admin.id());
        OwnerVerificationDto app = requireById(appId);
        jdbc.update(
                """
                update public.verificacion_dueno_solicitud
                set estado = 'SUSPENDIDA',
                    motivo_decision = ?,
                    revisado_por = ?,
                    revisado_en = now(),
                    actualizado_en = now()
                where id_solicitud = ?
                """,
                reason.strip(),
                adminId,
                appId);
        if (app.venueId() != null) {
            jdbc.update(
                    "update public.sede set estado = 'S', estado_verificacion = 'SUSPENDIDA', fecmod = now(), usmod = 'ADMIN' where id_sede = ?",
                    app.venueId());
        }
        logHistory(appId, adminId, admin.rol(), "SUSPENDER", app.status(), "SUSPENDIDA", reason.strip(), ip);
        return requireById(appId);
    }

    public SignedUrlResponse issueAdminDocumentViewerUrl(
            AuthUserDto admin, String ip, String userAgent, UUID appId, UUID fileId) {
        requireAdmin(admin);
        OwnerVerificationDto app = requireById(appId);
        boolean belongsToApp =
                Objects.equals(fileId, app.archivoDniFrente())
                        || Objects.equals(fileId, app.archivoDniReverso())
                        || Objects.equals(fileId, app.archivoSelfieDni())
                        || Objects.equals(fileId, app.archivoDocumentoLocal())
                        || Objects.equals(fileId, app.archivoFotoConCodigo())
                        || Objects.equals(fileId, app.archivoFotoCanchaGps());
        if (!belongsToApp) {
            throw error(HttpStatus.NOT_FOUND, "El documento solicitado no pertenece a esta verificación");
        }
        return secureFileService.issueSignedUrl(admin, ip, userAgent, fileId, true);
    }

    // ==================== HELPERS INTERNOS ====================

    private void validateRequiredLayersForSubmission(OwnerVerificationDto app) {
        if (!VerificationModels.isValidPeruvianDni(app.dni())
                || app.nombresCompletos() == null
                || app.nombresCompletos().isBlank()) {
            throw error(HttpStatus.BAD_REQUEST, "Capa 1: Completa un DNI válido de 8 dígitos y tus nombres completos");
        }
        if ("EMPRESA".equals(app.tipoTitular())) {
            if (!VerificationModels.isValidPeruvianRuc(app.ruc())
                    || app.razonSocial() == null
                    || app.razonSocial().isBlank()
                    || app.rucActividadEconomica() == null
                    || app.rucActividadEconomica().isBlank()) {
                throw error(
                        HttpStatus.BAD_REQUEST,
                        "Capa 1: Para empresas es obligatorio un RUC válido (módulo 11), razón social y actividad económica");
            }
        }
        if (app.archivoDniFrente() == null || app.archivoDniReverso() == null || app.archivoSelfieDni() == null) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "Capa 1: Sube el DNI (frente y reverso) y la selfie sosteniendo el DNI");
        }
        if (app.tipoDocumentoLocal() == null || app.archivoDocumentoLocal() == null) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "Capa 2: Sube un documento que acredite vínculo con el local (licencia, SUNARP, contrato o poder)");
        }
        if (app.nombreSede() == null
                || app.nombreSede().isBlank()
                || app.direccionDeclarada() == null
                || app.direccionDeclarada().isBlank()
                || app.distritoDeclarado() == null
                || app.distritoDeclarado().isBlank()) {
            throw error(HttpStatus.BAD_REQUEST, "Capa 3: Completa el nombre, dirección y distrito de la sede");
        }
        if (app.archivoFotoConCodigo() == null) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "Capa 3: Sube la foto de la cancha mostrando el código único " + app.codigoFotoUnico());
        }
        if (app.metodoCobro() == null || app.titularCobroNombre() == null || app.titularCobroDocumento() == null) {
            throw error(HttpStatus.BAD_REQUEST, "Capa 4: Completa los datos de tu cuenta bancaria o Yape de cobro");
        }
        if (!app.titularCoincide()) {
            throw error(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "Capa 4: El titular de la cuenta bancaria o Yape debe coincidir exactamente con la persona o empresa de la Capa 1");
        }
        if (!app.declaracionJuradaAceptada()) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "Capa 5: Debes aceptar la declaración jurada (borrador sujeto a revisión legal) antes de enviar");
        }
    }

    private int createOrActivateVerifiedVenue(OwnerVerificationDto app, UUID adminId) {
        String dirNorm = VerificationModels.normalizeAddress(app.direccionDeclarada(), app.distritoDeclarado());
        Instant now = clock.instant();
        Instant nextReverify = now.plus(reverificationDays, ChronoUnit.DAYS);
        Integer distritoId = resolveDistrictId(app.distritoDeclarado());

        if (app.venueId() != null) {
            jdbc.update(
                    """
                    update public.sede
                    set id_dueno = ?,
                        id_distrito = coalesce(?, id_distrito),
                        nombre = ?,
                        direccion = ?,
                        direccion_normalizada = ?,
                        telefono = coalesce(?, telefono),
                        latitud = coalesce(?, latitud),
                        longitud = coalesce(?, longitud),
                        estado = 'A',
                        estado_verificacion = 'VERIFICADA',
                        verificada_en = ?,
                        proxima_reverificacion_en = ?,
                        dias_retencion_pago = ?,
                        tope_reservas_diarias = ?,
                        fecmod = now(),
                        usmod = 'VERIFICACION'
                    where id_sede = ?
                    """,
                    app.userId(),
                    distritoId,
                    app.nombreSede(),
                    app.direccionDeclarada(),
                    dirNorm,
                    app.telefonoContacto(),
                    app.latitudDeclarada(),
                    app.longitudDeclarada(),
                    Timestamp.from(now),
                    Timestamp.from(nextReverify),
                    newVenueHoldDays,
                    newVenueDailyCap,
                    app.venueId());
            return app.venueId();
        }

        jdbc.query("select pg_advisory_xact_lock(99887766)", (rs, n) -> true);
        String seq = jdbc.queryForObject("select pg_get_serial_sequence('public.sede', 'id_sede')", String.class);
        if (seq != null && !seq.isBlank()) {
            KeyHolder keyHolder = new GeneratedKeyHolder();
            jdbc.update(
                    con -> {
                        PreparedStatement ps =
                                con.prepareStatement(
                                        """
                                        insert into public.sede (
                                            id_dueno, id_distrito, nombre, direccion, direccion_normalizada,
                                            telefono, latitud, longitud, rating, estado, estado_verificacion,
                                            verificada_en, proxima_reverificacion_en, dias_retencion_pago,
                                            tope_reservas_diarias, usucre, pccre
                                        ) values (?, ?, ?, ?, ?, ?, ?, ?, 4.5, 'A', 'VERIFICADA', ?, ?, ?, ?, ?, 'API')
                                        """,
                                        Statement.RETURN_GENERATED_KEYS);
                        ps.setObject(1, app.userId());
                        ps.setObject(2, distritoId);
                        ps.setString(3, app.nombreSede());
                        ps.setString(4, app.direccionDeclarada());
                        ps.setString(5, dirNorm);
                        ps.setString(6, app.telefonoContacto());
                        ps.setObject(7, app.latitudDeclarada() != null ? BigDecimal.valueOf(app.latitudDeclarada()) : null);
                        ps.setObject(8, app.longitudDeclarada() != null ? BigDecimal.valueOf(app.longitudDeclarada()) : null);
                        ps.setTimestamp(9, Timestamp.from(now));
                        ps.setTimestamp(10, Timestamp.from(nextReverify));
                        ps.setInt(11, newVenueHoldDays);
                        ps.setInt(12, newVenueDailyCap);
                        ps.setString(13, adminId.toString().substring(0, 8));
                        return ps;
                    },
                    keyHolder);
            return ((Number) keyHolder.getKeys().get("id_sede")).intValue();
        }

        Integer nextId = jdbc.queryForObject("select coalesce(max(id_sede), 0) + 1 from public.sede", Integer.class);
        int assignedId = nextId == null ? 1 : nextId;
        jdbc.update(
                """
                insert into public.sede (
                    id_sede, id_dueno, id_distrito, nombre, direccion, direccion_normalizada,
                    telefono, latitud, longitud, rating, estado, estado_verificacion,
                    verificada_en, proxima_reverificacion_en, dias_retencion_pago,
                    tope_reservas_diarias, usucre, pccre
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, 4.5, 'A', 'VERIFICADA', ?, ?, ?, ?, ?, 'API')
                """,
                assignedId,
                app.userId(),
                distritoId,
                app.nombreSede(),
                app.direccionDeclarada(),
                dirNorm,
                app.telefonoContacto(),
                app.latitudDeclarada() != null ? BigDecimal.valueOf(app.latitudDeclarada()) : null,
                app.longitudDeclarada() != null ? BigDecimal.valueOf(app.longitudDeclarada()) : null,
                Timestamp.from(now),
                Timestamp.from(nextReverify),
                newVenueHoldDays,
                newVenueDailyCap,
                adminId.toString().substring(0, 8));
        return assignedId;
    }

    private Integer resolveDistrictId(String districtName) {
        if (districtName != null && !districtName.isBlank()) {
            var matches =
                    jdbc.queryForList(
                            "select id_distrito from public.distrito where lower(nombre) = lower(?) and estado = 'A' limit 1",
                            Integer.class,
                            districtName.trim());
            if (!matches.isEmpty()) {
                return matches.getFirst();
            }
        }
        return jdbc.queryForObject("select min(id_distrito) from public.distrito where estado = 'A'", Integer.class);
    }

    private void promoteCustomerToOwner(UUID userId) {
        String currentRole =
                jdbc.queryForObject(
                        "select r.nombre from public.usuario u join public.rol r on r.id_rol = u.id_rol where u.id_usuario = ?",
                        String.class,
                        userId);
        if (Roles.isOwnerOrAdmin(currentRole)) {
            return;
        }
        var ownerRoles =
                jdbc.queryForList(
                        "select id_rol from public.rol where lower(nombre) in ('dueño','dueno','owner','propietario') and estado = 'A' order by id_rol limit 1",
                        Integer.class);
        if (ownerRoles.isEmpty()) {
            throw error(HttpStatus.CONFLICT, "El rol de dueño no está configurado; la solicitud no fue aprobada");
        }
        jdbc.update("update public.usuario set id_rol = ? where id_usuario = ?", ownerRoles.getFirst(), userId);
    }

    private UUID validateCleanOwnedFile(UUID userId, UUID incoming, UUID current) {
        if (incoming == null) {
            return current;
        }
        Boolean ok =
                jdbc.queryForObject(
                        """
                        select exists(
                            select 1 from public.archivo_seguro
                            where id_archivo = ?
                              and id_propietario = ?
                              and contexto = 'OWNER_VERIFICATION'
                              and estado = 'limpio'
                        )
                        """,
                        Boolean.class,
                        incoming,
                        userId);
        if (!Boolean.TRUE.equals(ok)) {
            throw error(
                    HttpStatus.BAD_REQUEST,
                    "El archivo adjunto no está verificado como limpio o no pertenece a tu cuenta");
        }
        return incoming;
    }

    private double[] readFileGps(UUID fileId) {
        var rows =
                jdbc.queryForList(
                        "select gps_latitud, gps_longitud from public.archivo_seguro where id_archivo = ? and gps_latitud is not null and gps_longitud is not null",
                        fileId);
        if (rows.isEmpty()) {
            return null;
        }
        var r = rows.getFirst();
        return new double[] {
            ((Number) r.get("gps_latitud")).doubleValue(),
            ((Number) r.get("gps_longitud")).doubleValue()
        };
    }

    private OwnerVerificationDto requireOwned(UUID appId, UUID userId) {
        OwnerVerificationDto app = requireById(appId);
        if (!app.userId().equals(userId)) {
            throw error(HttpStatus.FORBIDDEN, "No tienes acceso a esta solicitud");
        }
        return app;
    }

    private OwnerVerificationDto requireById(UUID appId) {
        return jdbc.query(selectSql() + " where id_solicitud = ?", this::mapRow, appId)
                .stream()
                .findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Solicitud de verificación no encontrada"));
    }

    private void logHistory(
            UUID appId,
            UUID actorId,
            String role,
            String action,
            String prevStatus,
            String newStatus,
            String reason,
            String ip) {
        jdbc.update(
                """
                insert into public.verificacion_dueno_historial
                    (id_solicitud, id_actor, rol_actor, accion, estado_anterior, estado_nuevo, motivo, ip_origen)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                appId,
                actorId,
                role == null ? "cliente" : role,
                action,
                prevStatus,
                newStatus,
                reason,
                ip);
    }

    private static void requireAdmin(AuthUserDto actor) {
        if (actor == null || !Roles.isSuperAdmin(actor.rol())) {
            throw error(HttpStatus.FORBIDDEN, "Solo el administrador de plataforma puede revisar verificaciones");
        }
    }

    private String generateUniqueCode() {
        return "CAN-" + (1000 + random.nextInt(9000));
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw.trim());
        } catch (Exception ex) {
            throw error(HttpStatus.BAD_REQUEST, "Identificador inválido");
        }
    }

    private static String cleanOrKeep(String incoming, String current) {
        if (incoming == null) return current;
        String trimmed = incoming.trim();
        return trimmed.isEmpty() ? current : trimmed;
    }

    private static String cleanDigits(String incoming, String current) {
        if (incoming == null) return current;
        String digits = incoming.replaceAll("\\D", "");
        return digits.isEmpty() ? current : digits;
    }

    private static String normalizePhone(String raw) {
        return raw == null ? "" : raw.replaceAll("\\D", "");
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }

    private static String selectSql() {
        return """
                select id_solicitud, id_usuario, id_sede, estado, paso_actual,
                       tipo_titular, dni, nombres_completos, ruc, razon_social,
                       ruc_estado_sunat, ruc_condicion_sunat, ruc_actividad_economica,
                       reniec_validado, sunat_validado, telefono_contacto, telefono_verificado,
                       correo_contacto, correo_verificado, archivo_dni_frente, archivo_dni_reverso,
                       archivo_selfie_dni, tipo_documento_local, archivo_documento_local,
                       nombre_sede, direccion_declarada, distrito_declarado, latitud_declarada,
                       longitud_declarada, google_maps_url, codigo_foto_unico,
                       archivo_foto_con_codigo, archivo_foto_cancha_gps, gps_distancia_metros,
                       gps_dentro_tolerancia, videollamada_fecha, videollamada_enlace,
                       videollamada_estado, visita_presencial_estado, visita_presencial_notas,
                       metodo_cobro, banco_nombre, cuenta_o_cci_enmascarada, yape_telefono,
                       titular_cobro_nombre, titular_cobro_documento, titular_coincide,
                       declaracion_jurada_aceptada, declaracion_jurada_version,
                       declaracion_jurada_aceptada_en, en_disputa_direccion,
                       checklist_capa1_identidad, checklist_capa2_local, checklist_capa3_cancha,
                       checklist_capa4_cobro, checklist_capa5_jurada, motivo_decision,
                       revisado_en, proxima_reverificacion_en, creado_en, actualizado_en
                from public.verificacion_dueno_solicitud
                """;
    }

    private OwnerVerificationDto mapRow(ResultSet rs, int rowNum) throws SQLException {
        int venueVal = rs.getInt("id_sede");
        Integer venueId = rs.wasNull() ? null : venueVal;
        double latVal = rs.getDouble("latitud_declarada");
        Double lat = rs.wasNull() ? null : latVal;
        double lonVal = rs.getDouble("longitud_declarada");
        Double lon = rs.wasNull() ? null : lonVal;
        int distVal = rs.getInt("gps_distancia_metros");
        Integer dist = rs.wasNull() ? null : distVal;
        boolean gpsTolVal = rs.getBoolean("gps_dentro_tolerancia");
        Boolean gpsTol = rs.wasNull() ? null : gpsTolVal;

        return new OwnerVerificationDto(
                rs.getObject("id_solicitud", UUID.class),
                rs.getObject("id_usuario", UUID.class),
                venueId,
                rs.getString("estado"),
                rs.getInt("paso_actual"),
                rs.getString("tipo_titular"),
                rs.getString("dni"),
                rs.getString("nombres_completos"),
                rs.getString("ruc"),
                rs.getString("razon_social"),
                rs.getString("ruc_estado_sunat"),
                rs.getString("ruc_condicion_sunat"),
                rs.getString("ruc_actividad_economica"),
                rs.getBoolean("reniec_validado"),
                rs.getBoolean("sunat_validado"),
                rs.getString("telefono_contacto"),
                rs.getBoolean("telefono_verificado"),
                rs.getString("correo_contacto"),
                rs.getBoolean("correo_verificado"),
                rs.getObject("archivo_dni_frente", UUID.class),
                rs.getObject("archivo_dni_reverso", UUID.class),
                rs.getObject("archivo_selfie_dni", UUID.class),
                rs.getString("tipo_documento_local"),
                rs.getObject("archivo_documento_local", UUID.class),
                rs.getString("nombre_sede"),
                rs.getString("direccion_declarada"),
                rs.getString("distrito_declarado"),
                lat,
                lon,
                rs.getString("google_maps_url"),
                rs.getString("codigo_foto_unico"),
                rs.getObject("archivo_foto_con_codigo", UUID.class),
                rs.getObject("archivo_foto_cancha_gps", UUID.class),
                dist,
                gpsTol,
                toInstant(rs.getTimestamp("videollamada_fecha")),
                rs.getString("videollamada_enlace"),
                rs.getString("videollamada_estado"),
                rs.getString("visita_presencial_estado"),
                rs.getString("visita_presencial_notas"),
                rs.getString("metodo_cobro"),
                rs.getString("banco_nombre"),
                rs.getString("cuenta_o_cci_enmascarada"),
                rs.getString("yape_telefono"),
                rs.getString("titular_cobro_nombre"),
                rs.getString("titular_cobro_documento"),
                rs.getBoolean("titular_coincide"),
                rs.getBoolean("declaracion_jurada_aceptada"),
                rs.getString("declaracion_jurada_version"),
                toInstant(rs.getTimestamp("declaracion_jurada_aceptada_en")),
                rs.getBoolean("en_disputa_direccion"),
                rs.getBoolean("checklist_capa1_identidad"),
                rs.getBoolean("checklist_capa2_local"),
                rs.getBoolean("checklist_capa3_cancha"),
                rs.getBoolean("checklist_capa4_cobro"),
                rs.getBoolean("checklist_capa5_jurada"),
                rs.getString("motivo_decision"),
                toInstant(rs.getTimestamp("revisado_en")),
                toInstant(rs.getTimestamp("proxima_reverificacion_en")),
                toInstant(rs.getTimestamp("creado_en")),
                toInstant(rs.getTimestamp("actualizado_en")));
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
