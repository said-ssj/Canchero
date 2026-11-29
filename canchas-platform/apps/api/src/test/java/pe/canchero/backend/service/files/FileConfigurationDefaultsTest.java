package pe.canchero.backend.service.files;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import static org.junit.jupiter.api.Assertions.*;

class FileConfigurationDefaultsTest {
    private AnnotationConfigApplicationContext context(Map<String,Object> overrides) {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().remove("systemProperties");
        context.getEnvironment().getPropertySources().remove("systemEnvironment");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("audit-test",overrides));
        context.register(FileUploadProperties.class);
        return context;
    }
    @Test void missingEnvironmentDefaultsToProductionAndRejectsMissingProtection() {
        try(var context=context(Map.of("FILES_SIGNING_SECRET","unit-test-secret-with-at-least-thirty-two-bytes"))) {
            context.refresh();
            var properties=context.getBean(FileUploadProperties.class);
            assertTrue(properties.isProduction());
            var rejection=assertThrows(FileRejectionException.class,()->new AntivirusRouter(properties).scanOrThrow(new byte[]{1,2,3}));
            assertEquals("ANTIVIRUS_UNAVAILABLE",rejection.rejectionCode());
            assertThrows(IllegalStateException.class,()->new SensitiveEnvelopeCrypto(properties));
        }
    }
    @Test void misspelledEnvironmentCannotEnableDevelopmentFallback() {
        try(var context=context(Map.of("APP_ENVIRONMENT","produciton","FILES_SIGNING_SECRET","unit-test-secret-with-at-least-thirty-two-bytes"))) {
            assertThrows(org.springframework.beans.BeansException.class,context::refresh);
        }
    }
}
