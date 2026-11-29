package pe.canchero.backend.service.files;

import pe.canchero.backend.service.files.FileDomainModels.AntivirusResult;

import java.nio.charset.StandardCharsets;

/**
 * Escáner de desarrollo/pruebas cuando no hay un daemon clamd local activo.
 * Nunca está habilitado en producción; permite validar el flujo pendiente -> limpio -> rechazado
 * detectando la firma de prueba estándar EICAR.
 */
public class LocalEicarDevScanner implements AntivirusScanner {

    private static final String EICAR_SIGNATURE =
            "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";

    @Override
    public String engineName() {
        return "local-eicar-dev";
    }

    @Override
    public AntivirusResult scan(byte[] content) {
        String ascii = new String(content, StandardCharsets.ISO_8859_1);
        if (ascii.contains(EICAR_SIGNATURE)) {
            return new AntivirusResult(false, "infectado", engineName(), "Eicar-Signature");
        }
        return new AntivirusResult(true, "limpio", engineName(), null);
    }
}
