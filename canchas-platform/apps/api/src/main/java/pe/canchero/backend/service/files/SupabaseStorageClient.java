package pe.canchero.backend.service.files;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

/**
 * Cliente HTTP hacia Supabase Storage API usando buckets privados y clave service_role SOLO en servidor.
 */
public class SupabaseStorageClient implements StorageObjectClient {

    private final String projectUrl;
    private final String serviceRoleKey;
    private final Duration timeout;
    private final HttpClient http;
    private final ObjectMapper json;

    public SupabaseStorageClient(
            String projectUrl, String serviceRoleKey, int timeoutMs, ObjectMapper json) {
        this.projectUrl = projectUrl.replaceAll("/+$", "");
        this.serviceRoleKey = serviceRoleKey;
        this.timeout = Duration.ofMillis(Math.max(1000, timeoutMs));
        this.http = HttpClient.newBuilder().connectTimeout(this.timeout).build();
        this.json = json;
    }

    @Override
    public boolean supportsDirectPresignedUpload() {
        return true;
    }

    @Override
    public Optional<String> createSignedUploadUrl(String bucket, String objectKey) {
        try {
            HttpRequest req =
                    baseBuilder("/storage/v1/object/upload/sign/" + bucket + "/" + encodePath(objectKey))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{}"))
                            .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                return Optional.empty();
            }
            JsonNode tree = json.readTree(res.body());
            String path = tree.hasNonNull("url") ? tree.get("url").asText() : tree.path("signedURL").asText("");
            if (path.isBlank()) {
                return Optional.empty();
            }
            if (path.startsWith("https://") || path.startsWith("http://")) {
                return Optional.of(path);
            }
            String prefix = path.startsWith("/storage/v1") ? "" : "/storage/v1";
            return Optional.of(projectUrl + prefix + (path.startsWith("/") ? path : "/" + path));
        } catch (Exception ex) {
            return Optional.empty();
        }
    }

    @Override
    public void putObject(String bucket, String objectKey, byte[] content, String contentType) {
        try {
            HttpRequest req =
                    baseBuilder("/storage/v1/object/" + bucket + "/" + encodePath(objectKey))
                            .header("Content-Type", contentType == null ? "application/octet-stream" : contentType)
                            .header("x-upsert", "true")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(content))
                            .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                throw new FileRejectionException(
                        HttpStatus.BAD_GATEWAY,
                        "STORAGE_WRITE_ERROR",
                        "No se pudo guardar el archivo en el almacenamiento privado");
            }
        } catch (FileRejectionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new FileRejectionException(
                    HttpStatus.BAD_GATEWAY,
                    "STORAGE_WRITE_ERROR",
                    "Error de comunicación al guardar en almacenamiento privado");
        }
    }

    @Override
    public Optional<byte[]> getObjectBounded(String bucket, String objectKey, long maxBytes) {
        try {
            HttpRequest req =
                    baseBuilder("/storage/v1/object/authenticated/" + bucket + "/" + encodePath(objectKey))
                            .GET()
                            .build();
            HttpResponse<InputStream> res = http.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (res.statusCode() == 404 || res.statusCode() == 400) {
                try (InputStream ignored = res.body()) {
                    return Optional.empty();
                }
            }
            if (res.statusCode() < 200 || res.statusCode() >= 300) {
                throw new FileRejectionException(
                        HttpStatus.BAD_GATEWAY,
                        "STORAGE_READ_ERROR",
                        "No se pudo leer el archivo del almacenamiento privado");
            }
            try (InputStream in = res.body()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                long total = 0;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > maxBytes) {
                        throw new FileRejectionException(
                                HttpStatus.PAYLOAD_TOO_LARGE,
                                "SIZE_LIMIT_EXCEEDED",
                                "El archivo subido excede el tamaño máximo permitido");
                    }
                    out.write(buffer, 0, read);
                }
                return Optional.of(out.toByteArray());
            }
        } catch (FileRejectionException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new FileRejectionException(
                    HttpStatus.BAD_GATEWAY,
                    "STORAGE_READ_ERROR",
                    "No se pudo descargar el archivo desde el almacenamiento privado");
        }
    }

    @Override
    public void deleteObject(String bucket, String objectKey) {
        if (bucket == null || objectKey == null || objectKey.isBlank()) {
            return;
        }
        try {
            HttpRequest req =
                    baseBuilder("/storage/v1/object/" + bucket + "/" + encodePath(objectKey))
                            .DELETE()
                            .build();
            http.send(req, HttpResponse.BodyHandlers.discarding());
        } catch (Exception ignored) {
            // Limpieza best-effort en borrado/abort.
        }
    }

    private HttpRequest.Builder baseBuilder(String path) {
        return HttpRequest.newBuilder()
                .uri(URI.create(projectUrl + path))
                .timeout(timeout)
                .header("Authorization", "Bearer " + serviceRoleKey)
                .header("apikey", serviceRoleKey);
    }

    private static String encodePath(String rawPath) {
        String[] parts = rawPath.split("/");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(java.net.URLEncoder.encode(parts[i], StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return sb.toString();
    }
}
