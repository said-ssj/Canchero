package pe.canchero.backend.service.files;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

import java.util.Optional;

/**
 * Selecciona el cliente de bucket privado adecuado y aplica fail-closed en producción
 * si Supabase Storage no está configurado con SUPABASE_SERVICE_ROLE_KEY.
 */
@Component
public class StorageRouter implements StorageObjectClient {

    private final StorageObjectClient delegate;

    @Autowired
    public StorageRouter(FileUploadProperties properties, ObjectMapper json) {
        this(selectClient(properties, json));
    }

    public StorageRouter(StorageObjectClient delegate) {
        this.delegate = delegate;
    }

    private static StorageObjectClient selectClient(FileUploadProperties props, ObjectMapper json) {
        boolean supabaseReady = !props.supabaseUrl().isBlank() && !props.supabaseServiceRoleKey().isBlank();
        String mode = props.storageMode();

        if ("supabase".equals(mode) || ("auto".equals(mode) && supabaseReady)) {
            if (!supabaseReady) {
                return unavailableClient();
            }
            return new SupabaseStorageClient(
                    props.supabaseUrl(),
                    props.supabaseServiceRoleKey(),
                    props.storageTimeoutMs(),
                    json);
        }

        if (props.isProduction()) {
            return unavailableClient();
        }

        if ("memory".equals(mode) || "auto".equals(mode)) {
            return new InMemoryStorageObjectClient();
        }
        return unavailableClient();
    }

    private static StorageObjectClient unavailableClient() {
        return new StorageObjectClient() {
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
                throw new FileRejectionException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "STORAGE_UNCONFIGURED",
                        "El bucket privado de almacenamiento no está configurado en el servidor");
            }

            @Override
            public Optional<byte[]> getObjectBounded(String bucket, String objectKey, long maxBytes) {
                throw new FileRejectionException(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "STORAGE_UNCONFIGURED",
                        "El bucket privado de almacenamiento no está configurado en el servidor");
            }

            @Override
            public void deleteObject(String bucket, String objectKey) {}
        };
    }

    @Override
    public boolean supportsDirectPresignedUpload() {
        return delegate.supportsDirectPresignedUpload();
    }

    @Override
    public Optional<String> createSignedUploadUrl(String bucket, String objectKey) {
        return delegate.createSignedUploadUrl(bucket, objectKey);
    }

    @Override
    public void putObject(String bucket, String objectKey, byte[] content, String contentType) {
        delegate.putObject(bucket, objectKey, content, contentType);
    }

    @Override
    public Optional<byte[]> getObjectBounded(String bucket, String objectKey, long maxBytes) {
        return delegate.getObjectBounded(bucket, objectKey, maxBytes);
    }

    @Override
    public void deleteObject(String bucket, String objectKey) {
        delegate.deleteObject(bucket, objectKey);
    }
}
