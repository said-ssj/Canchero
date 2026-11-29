package pe.canchero.backend.service.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.verification.VerificationModels.IdentityLookupResponse;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/**
 * Cliente configurable para APIs peruanas de RENIEC/SUNAT (apisperu, decolecta, migo o none).
 * Nunca inventa coincidencias cuando no hay un proveedor real configurado.
 */
@Component
public class HttpIdentityRegistryClient implements IdentityRegistryClient {

    private final String provider;
    private final String token;
    private final HttpClient http;
    private final ObjectMapper json;

    @Autowired
    public HttpIdentityRegistryClient(
            @Value("${IDENTITY_API_PROVIDER:none}") String provider,
            @Value("${IDENTITY_API_TOKEN:}") String token,
            ObjectMapper json) {
        this.provider = provider == null ? "none" : provider.trim().toLowerCase(Locale.ROOT);
        this.token = token == null ? "" : token.trim();
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
        this.json = json;
    }

    @Override
    public String providerName() {
        return provider;
    }

    @Override
    public boolean isConfigured() {
        return !"none".equals(provider) && !provider.isBlank() && !token.isBlank();
    }

    @Override
    public IdentityLookupResponse lookup(
            String tipoTitular, String dni, String declaredName, String ruc) {
        boolean dniValid = VerificationModels.isValidPeruvianDni(dni);
        boolean isEmpresa = "EMPRESA".equalsIgnoreCase(tipoTitular);
        boolean rucValid = !isEmpresa && (ruc == null || ruc.isBlank())
                ? true
                : VerificationModels.isValidPeruvianRuc(ruc);

        if (!dniValid || (isEmpresa && !rucValid)) {
            return new IdentityLookupResponse(
                    isConfigured(),
                    provider,
                    "INVALID_FORMAT",
                    dniValid,
                    rucValid,
                    false,
                    false,
                    null,
                    null,
                    null,
                    null,
                    !dniValid
                            ? "El DNI debe tener exactamente 8 dígitos."
                            : "El RUC no cumple el dígito verificador módulo 11 de SUNAT.");
        }

        if (!isConfigured()) {
            return new IdentityLookupResponse(
                    false,
                    "none",
                    "MANUAL_REVIEW_REQUIRED",
                    dniValid,
                    rucValid,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "Proveedor RENIEC/SUNAT pendiente de selección; el administrador verificará DNI/RUC y documentos manualmente.");
        }

        try {
            String fullName = queryDniName(dni.trim());
            Boolean reniecMatch =
                    fullName != null && declaredName != null
                            ? VerificationModels.normalizeText(fullName)
                                    .contains(VerificationModels.normalizeText(declaredName))
                                    || VerificationModels.normalizeText(declaredName)
                                            .contains(VerificationModels.normalizeText(fullName))
                            : null;

            String businessName = null;
            String estado = null;
            String condicion = null;
            String actividad = null;
            Boolean sunatOk = null;

            if (ruc != null && !ruc.isBlank()) {
                JsonNode rucNode = queryRuc(ruc.trim());
                businessName = textAny(rucNode, "razonSocial", "nombre_o_razon_social", "razon_social");
                estado = textAny(rucNode, "estado", "estado_del_contribuyente");
                condicion = textAny(rucNode, "condicion", "condicion_de_domicilio");
                actividad = textAny(rucNode, "actividadEconomica", "ciiu", "actEconomicas");
                sunatOk =
                        "ACTIVO".equalsIgnoreCase(String.valueOf(estado).trim())
                                && "HABIDO".equalsIgnoreCase(String.valueOf(condicion).trim());
            }

            return new IdentityLookupResponse(
                    true,
                    provider,
                    "VERIFIED",
                    dniValid,
                    rucValid,
                    reniecMatch,
                    sunatOk,
                    isEmpresa && businessName != null ? businessName : fullName,
                    estado,
                    condicion,
                    actividad,
                    "Consulta completada ante proveedor " + provider.toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            return new IdentityLookupResponse(
                    true,
                    provider,
                    "PROVIDER_ERROR",
                    dniValid,
                    rucValid,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "No se pudo consultar al proveedor externo (" + ex.getClass().getSimpleName() + "). Se requiere revisión manual.");
        }
    }

    private String queryDniName(String dni) throws Exception {
        String url = switch (provider) {
            case "apisperu" -> "https://dniruc.apisperu.com/api/v1/dni/" + dni + "?token=" + token;
            case "decolecta" -> "https://api.decolecta.com/v1/reniec/dni?numero=" + dni;
            case "migo" -> "https://api.migo.pe/api/v1/dni";
            default -> throw new IllegalStateException("Proveedor no soportado: " + provider);
        };
        HttpRequest.Builder req = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(8));
        if ("migo".equals(provider)) {
            req.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"token\":\"" + token + "\",\"dni\":\"" + dni + "\"}"));
        } else {
            if ("decolecta".equals(provider)) {
                req.header("Authorization", "Bearer " + token);
            }
            req.GET();
        }
        HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + res.statusCode());
        }
        JsonNode node = json.readTree(res.body());
        String full = textAny(node, "full_name", "nombre_completo");
        if (full != null) return full;
        String joined = (textAny(node, "nombres", "first_name") + " "
                + textAny(node, "apellidoPaterno", "first_last_name") + " "
                + textAny(node, "apellidoMaterno", "second_last_name")).trim();
        return joined.isBlank() ? null : joined;
    }

    private JsonNode queryRuc(String ruc) throws Exception {
        String url = switch (provider) {
            case "apisperu" -> "https://dniruc.apisperu.com/api/v1/ruc/" + ruc + "?token=" + token;
            case "decolecta" -> "https://api.decolecta.com/v1/sunat/ruc?numero=" + ruc;
            case "migo" -> "https://api.migo.pe/api/v1/ruc";
            default -> throw new IllegalStateException("Proveedor no soportado: " + provider);
        };
        HttpRequest.Builder req = HttpRequest.newBuilder().uri(URI.create(url)).timeout(Duration.ofSeconds(8));
        if ("migo".equals(provider)) {
            req.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("{\"token\":\"" + token + "\",\"ruc\":\"" + ruc + "\"}"));
        } else {
            if ("decolecta".equals(provider)) {
                req.header("Authorization", "Bearer " + token);
            }
            req.GET();
        }
        HttpResponse<String> res = http.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (res.statusCode() < 200 || res.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + res.statusCode());
        }
        return json.readTree(res.body());
    }

    private static String textAny(JsonNode node, String... fields) {
        if (node == null) return null;
        for (String f : fields) {
            JsonNode child = node.get(f);
            if (child != null && !child.isNull() && !child.asText("").isBlank()) {
                return child.asText().trim();
            }
        }
        return null;
    }
}
