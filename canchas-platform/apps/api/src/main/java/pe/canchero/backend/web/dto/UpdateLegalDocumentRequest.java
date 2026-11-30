package pe.canchero.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record UpdateLegalDocumentRequest(
        @NotBlank(message = "El contenido no puede estar vacío")
        @Size(max = 200000, message = "El contenido no puede superar los 200,000 caracteres")
        String contenido,

        @NotBlank(message = "La versión no puede estar vacía")
        @Size(max = 50, message = "La versión no puede superar los 50 caracteres")
        String version
) {}
