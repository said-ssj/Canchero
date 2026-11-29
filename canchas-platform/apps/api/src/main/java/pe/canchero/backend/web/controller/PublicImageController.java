package pe.canchero.backend.web.controller;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pe.canchero.backend.service.files.SecureFileService;
@RestController
@RequestMapping("/api/public-images")
public class PublicImageController {
 private final SecureFileService files;
 public PublicImageController(SecureFileService files){this.files=files;}
 @ExceptionHandler(pe.canchero.backend.service.files.FileDomainModels.FileRejectionException.class)
 public ResponseEntity<Void> rejected(pe.canchero.backend.service.files.FileDomainModels.FileRejectionException error) {
  return ResponseEntity.status(error.status()).build();
 }
 @GetMapping("/{id}") public ResponseEntity<byte[]> image(@PathVariable UUID id){
  var image=files.servePublicImage(id);
  return ResponseEntity.ok().cacheControl(CacheControl.noCache())
   .header("X-Content-Type-Options","nosniff").header("Content-Security-Policy","default-src 'none'; sandbox")
   .header("Referrer-Policy","no-referrer").contentType(MediaType.parseMediaType(image.mimeType())).body(image.bytes());
 }
}
