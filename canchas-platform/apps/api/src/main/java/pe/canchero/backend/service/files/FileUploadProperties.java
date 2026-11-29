package pe.canchero.backend.service.files;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;

/**
 * Propiedades centralizadas y cotas de seguridad del servicio de archivos (Fase 2).
 */
@Component
public class FileUploadProperties {

    private final long maxImageBytes;
    private final long maxDocumentBytes;
    private final int chunkSizeBytes;
    private final long userQuotaBytes;
    private final int maxPerChatMessage;
    private final int maxPerPost;
    private final int maxPerVerification;
    private final String generalBucket;
    private final String sensitiveBucket;
    private final long generalSignedUrlTtlSeconds;
    private final long sensitiveSignedUrlTtlSeconds;
    private final int sensitiveRetentionDays;
    private final int storageTimeoutMs;
    private final int clamavTimeoutMs;
    private final int rateLimitUserPerMinute;
    private final int rateLimitIpPerMinute;
    private final String environment;
    private final String storageMode;
    private final String avMode;
    private final String clamavHost;
    private final int clamavPort;
    private final String supabaseUrl;
    private final String supabaseServiceRoleKey;
    private final byte[] signingSecretBytes;
    private final String sensitiveEncryptionKeyBase64;

    @Autowired
    public FileUploadProperties(
            @Value("${FILES_MAX_IMAGE_BYTES:5242880}") long maxImageBytes,
            @Value("${FILES_MAX_DOCUMENT_BYTES:10485760}") long maxDocumentBytes,
            @Value("${FILES_CHUNK_SIZE_BYTES:1048576}") int chunkSizeBytes,
            @Value("${FILES_USER_QUOTA_BYTES:104857600}") long userQuotaBytes,
            @Value("${FILES_MAX_PER_CHAT_MESSAGE:5}") int maxPerChatMessage,
            @Value("${FILES_MAX_PER_POST:5}") int maxPerPost,
            @Value("${FILES_MAX_PER_VERIFICATION:10}") int maxPerVerification,
            @Value("${FILES_BUCKET_GENERAL:canchero-private-media}") String generalBucket,
            @Value("${FILES_BUCKET_SENSITIVE:canchero-kyc-sensitive}") String sensitiveBucket,
            @Value("${FILES_SIGNED_URL_TTL_SECONDS:120}") long generalSignedUrlTtlSeconds,
            @Value("${FILES_SENSITIVE_SIGNED_URL_TTL_SECONDS:60}") long sensitiveSignedUrlTtlSeconds,
            @Value("${FILES_SENSITIVE_RETENTION_DAYS:180}") int sensitiveRetentionDays,
            @Value("${FILES_STORAGE_TIMEOUT_MS:15000}") int storageTimeoutMs,
            @Value("${CLAMAV_TIMEOUT_MS:15000}") int clamavTimeoutMs,
            @Value("${FILES_RATE_LIMIT_USER_PER_MINUTE:20}") int rateLimitUserPerMinute,
            @Value("${FILES_RATE_LIMIT_IP_PER_MINUTE:40}") int rateLimitIpPerMinute,
            @Value("${APP_ENVIRONMENT:production}") String environment,
            @Value("${FILES_STORAGE_MODE:auto}") String storageMode,
            @Value("${FILES_AV_MODE:auto}") String avMode,
            @Value("${CLAMAV_HOST:}") String clamavHost,
            @Value("${CLAMAV_PORT:3310}") int clamavPort,
            @Value("${SUPABASE_URL:}") String supabaseUrl,
            @Value("${SUPABASE_SERVICE_ROLE_KEY:}") String supabaseServiceRoleKey,
            @Value("${FILES_SIGNING_SECRET:}") String filesSigningSecret,
            @Value("${APP_AUTH_TOKEN_SECRET:}") String authTokenSecret,
            @Value("${SUPABASE_JWT_SECRET:}") String legacyJwtSecret,
            @Value("${FILES_SENSITIVE_ENCRYPTION_KEY:}") String sensitiveEncryptionKeyBase64) {
        this.maxImageBytes = Math.max(1024L, maxImageBytes);
        this.maxDocumentBytes = Math.max(1024L, maxDocumentBytes);
        this.chunkSizeBytes = Math.max(65536, chunkSizeBytes);
        this.userQuotaBytes = Math.max(1024L, userQuotaBytes);
        this.maxPerChatMessage = Math.max(1, maxPerChatMessage);
        this.maxPerPost = Math.max(1, maxPerPost);
        this.maxPerVerification = Math.max(1, maxPerVerification);
        this.generalBucket = cleanBucket(generalBucket, "canchero-private-media");
        this.sensitiveBucket = cleanBucket(sensitiveBucket, "canchero-kyc-sensitive");
        this.generalSignedUrlTtlSeconds = Math.max(15L, generalSignedUrlTtlSeconds);
        this.sensitiveSignedUrlTtlSeconds = Math.max(15L, sensitiveSignedUrlTtlSeconds);
        this.sensitiveRetentionDays = Math.max(1, sensitiveRetentionDays);
        this.storageTimeoutMs = Math.max(1000, storageTimeoutMs);
        this.clamavTimeoutMs = Math.max(1000, clamavTimeoutMs);
        this.rateLimitUserPerMinute = Math.max(1, rateLimitUserPerMinute);
        this.rateLimitIpPerMinute = Math.max(1, rateLimitIpPerMinute);
        this.environment = environment == null || environment.isBlank() ? "production" : environment.trim().toLowerCase(Locale.ROOT);
        if (!java.util.Set.of("development", "test", "production", "prod").contains(this.environment)) {
            throw new IllegalArgumentException("APP_ENVIRONMENT debe ser development, test o production");
        }
        this.storageMode = storageMode == null ? "auto" : storageMode.trim().toLowerCase(Locale.ROOT);
        this.avMode = avMode == null ? "auto" : avMode.trim().toLowerCase(Locale.ROOT);
        this.clamavHost = clamavHost == null ? "" : clamavHost.trim();
        this.clamavPort = clamavPort <= 0 ? 3310 : clamavPort;
        this.supabaseUrl = supabaseUrl == null ? "" : supabaseUrl.trim().replaceAll("/+$", "");
        this.supabaseServiceRoleKey = supabaseServiceRoleKey == null ? "" : supabaseServiceRoleKey.trim();
        this.sensitiveEncryptionKeyBase64 = sensitiveEncryptionKeyBase64 == null ? "" : sensitiveEncryptionKeyBase64.trim();
        this.signingSecretBytes = resolveSigningSecret(filesSigningSecret, authTokenSecret, legacyJwtSecret, isProduction());
    }

    public static FileUploadProperties defaultsForTests() {
        byte[] aesKey = new byte[32];
        new SecureRandom().nextBytes(aesKey);
        return new FileUploadProperties(
                5_242_880L,
                10_485_760L,
                1_048_576,
                104_857_600L,
                5,
                5,
                10,
                "canchero-private-media",
                "canchero-kyc-sensitive",
                120L,
                60L,
                180,
                15_000,
                15_000,
                20,
                40,
                "test",
                "memory",
                "local_eicar_dev",
                "",
                3310,
                "",
                "",
                "test-files-signing-secret-with-at-least-32-chars",
                "",
                "",
                Base64.getEncoder().encodeToString(aesKey)
        );
    }

    private static String cleanBucket(String candidate, String fallback) {
        if (candidate == null || candidate.isBlank()) {
            return fallback;
        }
        String clean = candidate.trim();
        if (!clean.matches("[a-z0-9][a-z0-9._-]{1,62}")) {
            throw new IllegalArgumentException("Nombre de bucket inválido: " + clean);
        }
        return clean;
    }

    private static byte[] resolveSigningSecret(
            String primary, String secondary, String legacy, boolean production) {
        for (String candidate : new String[] {primary, secondary, legacy}) {
            if (candidate != null && !candidate.isBlank()) {
                byte[] bytes = candidate.trim().getBytes(StandardCharsets.UTF_8);
                if (production && bytes.length < 32) {
                    throw new IllegalStateException(
                            "FILES_SIGNING_SECRET requiere al menos 32 bytes en producción");
                }
                if (bytes.length >= 16) {
                    return bytes;
                }
            }
        }
        if (production) {
            throw new IllegalStateException(
                    "FILES_SIGNING_SECRET es obligatorio en producción");
        }
        byte[] ephemeral = new byte[32];
        new SecureRandom().nextBytes(ephemeral);
        return ephemeral;
    }

    public boolean isProduction() {
        return "production".equalsIgnoreCase(environment) || "prod".equalsIgnoreCase(environment);
    }

    public long maxBytesFor(FileDomainModels.AllowedFileType type) {
        return type != null && type.isImage() ? maxImageBytes : maxDocumentBytes;
    }

    public int maxFilesFor(FileDomainModels.FileContext context) {
        return switch (context) {
            case CHAT_MESSAGE -> maxPerChatMessage;
            case COMMUNITY_POST -> maxPerPost;
            case PUBLIC_IMAGE -> 50;
            case OWNER_VERIFICATION -> maxPerVerification;
        };
    }

    public String bucketFor(FileDomainModels.FileContext context) {
        return context.isSensitive() ? sensitiveBucket : generalBucket;
    }

    public long signedUrlTtlFor(boolean sensitive) {
        return sensitive ? sensitiveSignedUrlTtlSeconds : generalSignedUrlTtlSeconds;
    }

    public long maxImageBytes() { return maxImageBytes; }
    public long maxDocumentBytes() { return maxDocumentBytes; }
    public int chunkSizeBytes() { return chunkSizeBytes; }
    public long userQuotaBytes() { return userQuotaBytes; }
    public int maxPerChatMessage() { return maxPerChatMessage; }
    public int maxPerPost() { return maxPerPost; }
    public int maxPerVerification() { return maxPerVerification; }
    public String generalBucket() { return generalBucket; }
    public String sensitiveBucket() { return sensitiveBucket; }
    public long generalSignedUrlTtlSeconds() { return generalSignedUrlTtlSeconds; }
    public long sensitiveSignedUrlTtlSeconds() { return sensitiveSignedUrlTtlSeconds; }
    public int sensitiveRetentionDays() { return sensitiveRetentionDays; }
    public int storageTimeoutMs() { return storageTimeoutMs; }
    public int clamavTimeoutMs() { return clamavTimeoutMs; }
    public int rateLimitUserPerMinute() { return rateLimitUserPerMinute; }
    public int rateLimitIpPerMinute() { return rateLimitIpPerMinute; }
    public String environment() { return environment; }
    public String storageMode() { return storageMode; }
    public String avMode() { return avMode; }
    public String clamavHost() { return clamavHost; }
    public int clamavPort() { return clamavPort; }
    public String supabaseUrl() { return supabaseUrl; }
    public String supabaseServiceRoleKey() { return supabaseServiceRoleKey; }
    public byte[] signingSecretBytes() { return signingSecretBytes.clone(); }
    public String sensitiveEncryptionKeyBase64() { return sensitiveEncryptionKeyBase64; }
}
