package pe.canchero.backend.service.files;

import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Tipos de dominio, códigos de rechazo y DTOs del servicio reutilizable de archivos seguros.
 */
public final class FileDomainModels {

    private FileDomainModels() {}

    public enum FileContext {
        CHAT_MESSAGE(false, false),
        COMMUNITY_POST(false, false),
        PUBLIC_IMAGE(false, false),
        OWNER_VERIFICATION(true, true);

        private final boolean sensitive;
        private final boolean preserveGpsBeforeStrip;

        FileContext(boolean sensitive, boolean preserveGpsBeforeStrip) {
            this.sensitive = sensitive;
            this.preserveGpsBeforeStrip = preserveGpsBeforeStrip;
        }

        public boolean isSensitive() {
            return sensitive;
        }

        public boolean preserveGpsBeforeStrip() {
            return preserveGpsBeforeStrip;
        }

        public static FileContext parse(String raw) {
            if (raw == null || raw.isBlank()) {
                throw new FileRejectionException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_CONTEXT",
                        "Contexto de carga inválido");
            }
            try {
                return FileContext.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                throw new FileRejectionException(
                        HttpStatus.BAD_REQUEST,
                        "INVALID_CONTEXT",
                        "Contexto de carga no permitido");
            }
        }
    }

    public enum AllowedFileType {
        JPEG("jpg", "image/jpeg", true, Set.of("jpg", "jpeg")),
        PNG("png", "image/png", true, Set.of("png")),
        WEBP("webp", "image/webp", true, Set.of("webp")),
        PDF("pdf", "application/pdf", false, Set.of("pdf")),
        DOCX(
                "docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                false,
                Set.of("docx"));

        private final String extension;
        private final String mimeType;
        private final boolean image;
        private final Set<String> acceptedExtensions;

        AllowedFileType(String extension, String mimeType, boolean image, Set<String> acceptedExtensions) {
            this.extension = extension;
            this.mimeType = mimeType;
            this.image = image;
            this.acceptedExtensions = acceptedExtensions;
        }

        public String extension() {
            return extension;
        }

        public String mimeType() {
            return mimeType;
        }

        public boolean isImage() {
            return image;
        }

        public static AllowedFileType fromExtension(String ext) {
            if (ext == null || ext.isBlank()) {
                return null;
            }
            String normalized = ext.trim().toLowerCase(Locale.ROOT);
            for (AllowedFileType type : values()) {
                if (type.acceptedExtensions.contains(normalized)) {
                    return type;
                }
            }
            return null;
        }
    }

    public enum FileScanStatus {
        pendiente,
        limpio,
        rechazado,
        eliminado
    }

    public static final class FileRejectionException extends RuntimeException {
        private final HttpStatus status;
        private final String rejectionCode;

        public FileRejectionException(HttpStatus status, String rejectionCode, String message) {
            super(message);
            this.status = status;
            this.rejectionCode = rejectionCode;
        }

        public HttpStatus status() {
            return status;
        }

        public String rejectionCode() {
            return rejectionCode;
        }
    }

    public record GpsMetadata(double latitude, double longitude, Instant capturedAt) {}

    public record SanitizedImage(
            byte[] bytes,
            AllowedFileType actualType,
            int width,
            int height,
            GpsMetadata gpsMetadata) {}

    public record AntivirusResult(boolean clean, String status, String engine, String signature) {}

    public record UploadInitRequest(
            String context,
            String resourceId,
            String subType,
            String originalName,
            String declaredMimeType,
            Long declaredSizeBytes,
            Integer totalChunks,
            String preferredMode) {}

    public record UploadInitResponse(
            UUID fileId,
            String estado,
            String uploadMode,
            String presignedUploadUrl,
            int chunkSizeBytes,
            int totalChunks,
            long maxAllowedBytes,
            String bucket) {}

    public record FileMetadataDto(
            UUID id,
            String context,
            String resourceId,
            String subType,
            String estado,
            String mimeType,
            String extension,
            Long sizeBytes,
            String sha256,
            Integer widthPx,
            Integer heightPx,
            Double gpsLatitude,
            Double gpsLongitude,
            Instant gpsCapturedAt,
            String antivirusStatus,
            String antivirusEngine,
            boolean sensitive,
            Instant retentionUntil,
            Instant createdAt) {}

    public record SignedUrlResponse(
            UUID fileId,
            String url,
            Instant expiresAt,
            long ttlSeconds,
            String disposition,
            String mimeType,
            String extension) {}

    public record QuotaDto(
            long usedBytes,
            long limitBytes,
            long remainingBytes,
            long maxImageBytes,
            long maxDocumentBytes) {}

    public record AuditEntryDto(
            long id,
            UUID fileId,
            UUID userId,
            String userRole,
            String action,
            String ip,
            String userAgent,
            String detail,
            Instant createdAt) {}

    public record RejectedAttemptDto(
            long id,
            UUID userId,
            String ip,
            String context,
            String rejectionCode,
            String detail,
            String declaredMime,
            Long declaredSizeBytes,
            Instant createdAt) {}

    public record ServedFileContent(
            byte[] bytes,
            String mimeType,
            String downloadFilename,
            String disposition,
            boolean sensitive) {}
}
