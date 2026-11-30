package pe.canchero.backend.web.dto;

import java.time.OffsetDateTime;

public record LegalDocumentResponse(
        String tipo,
        String version,
        String contenido,
        OffsetDateTime actualizadoEn,
        String actualizadoPor
) {}
