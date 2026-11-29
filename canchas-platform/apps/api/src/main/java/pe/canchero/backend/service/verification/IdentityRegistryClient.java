package pe.canchero.backend.service.verification;

import pe.canchero.backend.service.verification.VerificationModels.IdentityLookupResponse;

/**
 * Adaptador desacoplado para consulta de DNI (RENIEC) y RUC (SUNAT).
 */
public interface IdentityRegistryClient {
    String providerName();
    boolean isConfigured();
    IdentityLookupResponse lookup(String tipoTitular, String dni, String declaredName, String ruc);
}
