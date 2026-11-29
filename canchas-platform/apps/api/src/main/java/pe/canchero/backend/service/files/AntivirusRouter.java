package pe.canchero.backend.service.files;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.files.FileDomainModels.AntivirusResult;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;

/**
 * Enruta el escaneo antivirus aplicando fail-closed en producción si ClamAV no está configurado.
 */
@Component
public class AntivirusRouter {

    private final AntivirusScanner scanner;

    @Autowired
    public AntivirusRouter(FileUploadProperties properties) {
        this(selectScanner(properties));
    }

    public AntivirusRouter(AntivirusScanner scanner) {
        this.scanner = scanner;
    }

    private static AntivirusScanner selectScanner(FileUploadProperties properties) {
        boolean hasClamav = !properties.clamavHost().isBlank();
        String mode = properties.avMode();

        if ("clamav".equals(mode) || (hasClamav && !"local_eicar_dev".equals(mode))) {
            if (!hasClamav) {
                return unavailableScanner("clamav-unconfigured");
            }
            return new ClamAvAntivirusScanner(
                    properties.clamavHost(), properties.clamavPort(), properties.clamavTimeoutMs());
        }

        if (properties.isProduction()) {
            return unavailableScanner("clamav-required-in-production");
        }

        if ("auto".equals(mode) || "local_eicar_dev".equals(mode)) {
            return new LocalEicarDevScanner();
        }
        return unavailableScanner("av-disabled");
    }

    private static AntivirusScanner unavailableScanner(String reason) {
        return new AntivirusScanner() {
            @Override
            public String engineName() {
                return reason;
            }

            @Override
            public AntivirusResult scan(byte[] content) {
                return new AntivirusResult(false, "error", engineName(), "ANTIVIRUS_UNAVAILABLE");
            }
        };
    }

    public AntivirusResult scanOrThrow(byte[] content) {
        AntivirusResult result = scanner.scan(content);
        if ("error".equals(result.status())) {
            throw new FileRejectionException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "ANTIVIRUS_UNAVAILABLE",
                    "El servicio de escaneo antivirus no está disponible en este momento");
        }
        if (!result.clean()) {
            throw new FileRejectionException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "ANTIVIRUS_INFECTED",
                    "El archivo fue rechazado por el escáner de seguridad"
                            + (result.signature() != null ? " (" + result.signature() + ")" : ""));
        }
        return result;
    }

    public String activeEngineName() {
        return scanner.engineName();
    }
}
