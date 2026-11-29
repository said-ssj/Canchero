package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.TournamentInterestService;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.ErrorResponse;

@RestController
@RequestMapping("/api/tournaments")
public class TournamentInterestController {

    private final TournamentInterestService service;

    public TournamentInterestController(TournamentInterestService service) {
        this.service = service;
    }

    @ModelAttribute
    public void noCache(HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
    }

    @PostMapping("/interest")
    public ResponseEntity<TournamentInterestService.CreateInterestResponse> registerInterest(
            @RequestBody TournamentInterestService.CreateInterestRequest request,
            HttpServletRequest httpRequest) {
        Object rawUser = httpRequest.getAttribute("auth.user");
        AuthUserDto authUser = rawUser instanceof AuthUserDto u ? u : null;
        TournamentInterestService.CreateInterestResponse result =
                service.register(request, authUser, extractClientIp(httpRequest));
        HttpStatus status = result.alreadyRegistered() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(result);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> error(ResponseStatusException ex) {
        String msg = ex.getReason() != null && !ex.getReason().isBlank()
                ? ex.getReason()
                : "No se pudo registrar tu interés para torneos.";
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
