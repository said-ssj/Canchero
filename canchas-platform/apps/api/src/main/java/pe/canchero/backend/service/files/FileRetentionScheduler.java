package pe.canchero.backend.service.files;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Purga programada de cuarentenas abandonadas y documentos sensibles que superaron su plazo de retención.
 */
@Component
public class FileRetentionScheduler {

    private final SecureFileService secureFileService;

    public FileRetentionScheduler(SecureFileService secureFileService) {
        this.secureFileService = secureFileService;
    }

    @Scheduled(fixedDelay = 3_600_000L, initialDelay = 120_000L)
    public void runRetentionPurge() {
        secureFileService.purgeExpiredFiles();
    }
}
