package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.ClaimsBookService;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.ErrorResponse;

import java.util.List;

@RestController
@RequestMapping("/api/claims")
public class ClaimsBookController {

    private final ClaimsBookService claims;

    public ClaimsBookController(ClaimsBookService claims) {
        this.claims = claims;
    }

    @ModelAttribute
    public void noCache(HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
    }

    @PostMapping
    public ResponseEntity<ClaimsBookService.ClaimReceiptDto> submit(
            @RequestBody ClaimsBookService.CreateClaimRequest request,
            HttpServletRequest httpRequest) {
        Object rawUser = httpRequest.getAttribute("auth.user");
        AuthUserDto user = rawUser instanceof AuthUserDto u ? u : null;
        String clientIp = extractClientIp(httpRequest);
        return ResponseEntity.status(HttpStatus.CREATED).body(claims.submit(request, user, clientIp));
    }

    @GetMapping("/my")
    public List<ClaimsBookService.ClaimReceiptDto> myClaims(@RequestAttribute("auth.user") AuthUserDto user) {
        return claims.listMyClaims(user);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> error(ResponseStatusException ex) {
        String msg = ex.getReason() != null && !ex.getReason().isBlank()
                ? ex.getReason()
                : "No se pudo procesar tu solicitud en el Libro de Reclamaciones.";
        return ResponseEntity.status(ex.getStatusCode()).body(new ErrorResponse(msg));
    }

    private static String extractClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
