package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.TermsService;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.LegalDocumentResponse;
import pe.canchero.backend.web.dto.TermsResponse;
import pe.canchero.backend.web.dto.UpdateLegalDocumentRequest;
import pe.canchero.backend.web.dto.UpdateTermsRequest;

@RestController
@RequestMapping("/api/terms")
public class TermsController {
    private final TermsService service;

    public TermsController(TermsService service) {
        this.service = service;
    }

    @GetMapping
    public TermsResponse getTerms() {
        return service.getTerms();
    }

    @PutMapping
    public TermsResponse updateTerms(@Valid @RequestBody UpdateTermsRequest request, HttpServletRequest httpRequest) {
        return service.updateTerms(request, actor(httpRequest));
    }

    @GetMapping("/document/{tipo}")
    public LegalDocumentResponse getDocument(@PathVariable String tipo) {
        return service.getDocument(tipo);
    }

    @PutMapping("/document/{tipo}")
    public LegalDocumentResponse updateDocument(
            @PathVariable String tipo,
            @Valid @RequestBody UpdateLegalDocumentRequest request,
            HttpServletRequest httpRequest) {
        return service.updateDocument(tipo, request, actor(httpRequest));
    }

    private AuthUserDto actor(HttpServletRequest request) {
        Object value = request.getAttribute("auth.user");
        if (!(value instanceof AuthUserDto user)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sesión inválida o expirada");
        }
        return user;
    }
}
