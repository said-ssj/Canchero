package pe.canchero.backend.web.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.canchero.backend.service.PlatformThemeService;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.ErrorResponse;

/** GET público (lo usa toda la web al cargar); PUT solo superadmin. */
@RestController
@RequestMapping("/api/platform/theme")
public class PlatformThemeController {
    private final PlatformThemeService service;

    public PlatformThemeController(PlatformThemeService service) {
        this.service = service;
    }

    @GetMapping
    public PlatformThemeService.Theme get() {
        return service.get();
    }

    @PutMapping
    public PlatformThemeService.Theme update(@RequestBody PlatformThemeService.Theme request,
            @RequestAttribute("auth.user") AuthUserDto user) {
        return service.update(request, user);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> error(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(new ErrorResponse(e.getReason()));
    }
}
