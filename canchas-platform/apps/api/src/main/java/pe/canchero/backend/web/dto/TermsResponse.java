package pe.canchero.backend.web.dto;

import java.time.OffsetDateTime;

public record TermsResponse(
        String version,
        String contenido,
        OffsetDateTime actualizadoEn,
        String actualizadoPor
) {}
