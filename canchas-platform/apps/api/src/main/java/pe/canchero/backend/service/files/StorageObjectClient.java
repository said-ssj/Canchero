package pe.canchero.backend.service.files;

import java.util.Optional;

/**
 * Abstracción de almacenamiento en bucket privado externo (nunca disco local del servidor de la app).
 */
public interface StorageObjectClient {

    boolean supportsDirectPresignedUpload();

    Optional<String> createSignedUploadUrl(String bucket, String objectKey);

    void putObject(String bucket, String objectKey, byte[] content, String contentType);

    Optional<byte[]> getObjectBounded(String bucket, String objectKey, long maxBytes);

    void deleteObject(String bucket, String objectKey);
}
