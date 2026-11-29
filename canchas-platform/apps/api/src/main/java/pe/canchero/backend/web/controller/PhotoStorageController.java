package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.LoginIpLimiter;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.service.files.FileUploadProperties;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitRequest;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import pe.canchero.backend.web.dto.ErrorResponse;
import java.util.Arrays;
import pe.canchero.backend.web.dto.AuthUserDto;

@RestController
@RequestMapping("/api/storage")
public class PhotoStorageController {
    private static final Set<String> FOLDERS = Set.of("uploads", "canchas", "sedes/logos", "sedes/galeria");
    private final SecureFileService files;
    private final FileUploadProperties properties;

    public PhotoStorageController(SecureFileService files, FileUploadProperties properties) {
        this.files = files;
        this.properties = properties;
    }

    @ExceptionHandler(FileRejectionException.class)
    public ResponseEntity<ErrorResponse> rejected(FileRejectionException error) {
        return ResponseEntity.status(error.status()).body(new ErrorResponse(error.getMessage()));
    }

    public record UploadResponse(String url) {}

    @PostMapping(value = "/images", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<UploadResponse> uploadImage(
            @RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "uploads") String folder,
            HttpServletRequest request) throws IOException {
        Object rawUser = request.getAttribute("auth.user");
        if (!(rawUser instanceof AuthUserDto user))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Inicia sesión para subir una imagen");
        if (!FOLDERS.contains(folder))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Carpeta de imágenes no válida");
        if (file == null || file.isEmpty())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona una imagen");
        if (file.getSize() > 5L * 1024 * 1024)
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "La imagen supera el límite de 5 MB");
        // Compatibility endpoint: every image still passes quarantine, validation and antivirus.
        byte[] bytes = file.getBytes();
        int chunkSize = properties.chunkSizeBytes();
        int chunks = (int) ((bytes.length + (long) chunkSize - 1) / chunkSize);
        String ip = LoginIpLimiter.clientIp(request);
        String agent = request.getHeader("User-Agent");
        var upload = files.initUpload(user, ip, agent, new UploadInitRequest(
                "PUBLIC_IMAGE", null, folder, file.getOriginalFilename(), file.getContentType(),
                (long) bytes.length, chunks, "CHUNKED_API"));
        for (int i = 0; i < chunks; i++) {
            files.uploadChunk(user, ip, upload.fileId(), i,
                    Arrays.copyOfRange(bytes, i * chunkSize, Math.min(bytes.length, (i + 1) * chunkSize)));
        }
        var saved = files.completeUpload(user, ip, agent, upload.fileId());
        if (!"limpio".equals(saved.estado()) || saved.mimeType() == null || !saved.mimeType().startsWith("image/")) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "La imagen no superó la verificación");
        }
        String imageUrl = org.springframework.web.util.UriComponentsBuilder
                .fromUriString(request.getRequestURL().toString())
                .replacePath(request.getContextPath() + "/api/public-images/" + saved.id())
                .replaceQuery(null).build().toUriString();
        return ResponseEntity.ok(new UploadResponse(imageUrl));
    }
}
