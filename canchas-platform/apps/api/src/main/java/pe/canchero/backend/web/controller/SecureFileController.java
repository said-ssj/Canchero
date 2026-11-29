package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.canchero.backend.service.LoginIpLimiter;
import pe.canchero.backend.service.files.FileDomainModels.AuditEntryDto;
import pe.canchero.backend.service.files.FileDomainModels.FileMetadataDto;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import pe.canchero.backend.service.files.FileDomainModels.QuotaDto;
import pe.canchero.backend.service.files.FileDomainModels.RejectedAttemptDto;
import pe.canchero.backend.service.files.FileDomainModels.ServedFileContent;
import pe.canchero.backend.service.files.FileDomainModels.SignedUrlResponse;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitRequest;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitResponse;
import pe.canchero.backend.service.files.FileUploadProperties;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Endpoints del servicio centralizado de carga y descarga segura de archivos.
 */
@RestController
@RequestMapping("/api/files")
public class SecureFileController {

    private final SecureFileService files;
    private final FileUploadProperties properties;

    public SecureFileController(SecureFileService files, FileUploadProperties properties) {
        this.files = files;
        this.properties = properties;
    }

    @PostMapping("/uploads/init")
    public ResponseEntity<UploadInitResponse> initUpload(
            @RequestAttribute("auth.user") AuthUserDto user,
            @RequestBody UploadInitRequest request,
            HttpServletRequest http) {
        var res = files.initUpload(user, LoginIpLimiter.clientIp(http), userAgent(http), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(res);
    }

    @PutMapping(value = "/uploads/{fileId}/chunks/{chunkIndex}", consumes = MediaType.ALL_VALUE)
    public ResponseEntity<Map<String, Object>> uploadChunk(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID fileId,
            @PathVariable int chunkIndex,
            HttpServletRequest http)
            throws IOException {
        byte[] bounded = readBoundedBody(http.getInputStream(), properties.chunkSizeBytes());
        files.uploadChunk(user, LoginIpLimiter.clientIp(http), fileId, chunkIndex, bounded);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("ok", true, "chunkIndex", chunkIndex));
    }

    @PostMapping("/uploads/{fileId}/complete")
    public ResponseEntity<FileMetadataDto> completeUpload(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID fileId,
            HttpServletRequest http) {
        var res = files.completeUpload(user, LoginIpLimiter.clientIp(http), userAgent(http), fileId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(res);
    }

    @DeleteMapping("/uploads/{fileId}/abort")
    public ResponseEntity<Void> abortUpload(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID fileId,
            HttpServletRequest http) {
        files.abortUpload(user, LoginIpLimiter.clientIp(http), userAgent(http), fileId);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/quota")
    public ResponseEntity<QuotaDto> quota(@RequestAttribute("auth.user") AuthUserDto user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(files.getQuota(user));
    }

    @GetMapping("/{fileId}")
    public ResponseEntity<FileMetadataDto> metadata(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID fileId,
            HttpServletRequest http) {
        var dto = files.getMetadata(user, LoginIpLimiter.clientIp(http), userAgent(http), fileId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(dto);
    }

    @PostMapping("/{fileId}/signed-url")
    public ResponseEntity<SignedUrlResponse> signedUrl(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID fileId,
            @RequestParam(name = "disposition", defaultValue = "attachment") String disposition,
            HttpServletRequest http) {
        boolean inline = "inline".equalsIgnoreCase(disposition);
        var dto = files.issueSignedUrl(user, LoginIpLimiter.clientIp(http), userAgent(http), fileId, inline);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(dto);
    }

    @GetMapping("/{fileId}/content")
    public ResponseEntity<byte[]> downloadSignedContent(
            @PathVariable UUID fileId,
            @RequestParam("uid") UUID uid,
            @RequestParam("exp") long exp,
            @RequestParam(name = "disp", defaultValue = "attachment") String disp,
            @RequestParam(name = "w", required = false) Integer width,
            @RequestParam(name = "fmt", required = false) String format,
            @RequestParam("token") String token,
            HttpServletRequest http) {
        ServedFileContent served =
                files.serveSignedContent(
                        fileId,
                        uid,
                        exp,
                        disp,
                        width,
                        format,
                        token,
                        LoginIpLimiter.clientIp(http),
                        userAgent(http));
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Content-Security-Policy", "default-src 'none'; sandbox");
        headers.set("Referrer-Policy", "no-referrer");
        headers.set(
                HttpHeaders.CONTENT_DISPOSITION,
                served.disposition() + "; filename=\"" + served.downloadFilename() + "\"");
        headers.setCacheControl(CacheControl.noStore());
        headers.setContentType(MediaType.parseMediaType(served.mimeType()));
        headers.setContentLength(served.bytes().length);
        return new ResponseEntity<>(served.bytes(), headers, HttpStatus.OK);
    }

    @DeleteMapping("/{fileId}")
    public ResponseEntity<Void> deleteFile(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID fileId,
            @RequestParam(name = "reason", required = false) String reason,
            HttpServletRequest http) {
        files.deleteFile(user, LoginIpLimiter.clientIp(http), userAgent(http), fileId, reason);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/admin/audit/{fileId}")
    public ResponseEntity<List<AuditEntryDto>> auditLogs(
            @RequestAttribute("auth.user") AuthUserDto user, @PathVariable UUID fileId) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(files.listAuditLogs(user, fileId));
    }

    @GetMapping("/admin/rejected-attempts")
    public ResponseEntity<List<RejectedAttemptDto>> rejectedAttempts(
            @RequestAttribute("auth.user") AuthUserDto user) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(files.listRejectedAttempts(user));
    }

    @ExceptionHandler(FileRejectionException.class)
    public ResponseEntity<Map<String, String>> handleFileRejection(FileRejectionException ex) {
        return ResponseEntity.status(ex.status())
                .cacheControl(CacheControl.noStore())
                .body(Map.of("message", ex.getMessage(), "code", ex.rejectionCode()));
    }

    private static byte[] readBoundedBody(InputStream in, int maxChunkBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        long total = 0;
        while ((read = in.read(buffer)) != -1) {
            total += read;
            if (total > maxChunkBytes) {
                throw new FileRejectionException(
                        HttpStatus.PAYLOAD_TOO_LARGE,
                        "CHUNK_SIZE_EXCEEDED",
                        "El cuerpo del chunk excede el máximo permitido");
            }
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static String userAgent(HttpServletRequest req) {
        return req.getHeader("User-Agent");
    }
}
