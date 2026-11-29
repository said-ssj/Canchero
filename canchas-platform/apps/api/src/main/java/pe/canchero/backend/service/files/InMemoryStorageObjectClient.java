package pe.canchero.backend.service.files;

import org.springframework.http.HttpStatus;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Implementación en memoria únicamente para desarrollo local sin Supabase Storage o pruebas automatizadas.
 * Nunca escribe archivos al disco local del servidor de la aplicación.
 */
public class InMemoryStorageObjectClient implements StorageObjectClient {

    private final ConcurrentHashMap<String, byte[]> store = new ConcurrentHashMap<>();

    @Override
    public boolean supportsDirectPresignedUpload() {
        return false;
    }

    @Override
    public Optional<String> createSignedUploadUrl(String bucket, String objectKey) {
        return Optional.empty();
    }

    @Override
    public void putObject(String bucket, String objectKey, byte[] content, String contentType) {
        store.put(key(bucket, objectKey), content.clone());
    }

    @Override
    public Optional<byte[]> getObjectBounded(String bucket, String objectKey, long maxBytes) {
        byte[] data = store.get(key(bucket, objectKey));
        if (data == null) {
            return Optional.empty();
        }
        if (data.length > maxBytes) {
            throw new FileRejectionException(
                    HttpStatus.PAYLOAD_TOO_LARGE,
                    "SIZE_LIMIT_EXCEEDED",
                    "El archivo almacenado supera el límite permitido");
        }
        return Optional.of(data.clone());
    }

    @Override
    public void deleteObject(String bucket, String objectKey) {
        if (bucket != null && objectKey != null) {
            store.remove(key(bucket, objectKey));
        }
    }

    public boolean exists(String bucket, String objectKey) {
        return store.containsKey(key(bucket, objectKey));
    }

    private static String key(String bucket, String objectKey) {
        return bucket + "::" + objectKey;
    }
}
