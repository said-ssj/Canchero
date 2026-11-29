package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.alerts.VenueAlertService;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.ErrorResponse;

import java.util.UUID;

@RestController
@RequestMapping("/api/me/alerts")
public class VenueAlertController {

    private final VenueAlertService alerts;

    public VenueAlertController(VenueAlertService alerts) {
        this.alerts = alerts;
    }

    @ModelAttribute
    public void noCache(HttpServletResponse response) {
        response.setHeader("Cache-Control", "private, no-store");
    }

    @GetMapping("/summary")
    public VenueAlertService.AlertsSummaryDto summary(@RequestAttribute("auth.user") AuthUserDto user) {
        return alerts.summary(user);
    }

    @PutMapping("/subscriptions/{sedeId}")
    public VenueAlertService.VenueSubscriptionDto upsertSubscription(
            @PathVariable int sedeId,
            @RequestBody(required = false) VenueAlertService.UpsertSubscriptionRequest request,
            @RequestAttribute("auth.user") AuthUserDto user) {
        return alerts.upsertSubscription(user, sedeId, request);
    }

    @DeleteMapping("/subscriptions/{sedeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteSubscription(
            @PathVariable int sedeId,
            @RequestAttribute("auth.user") AuthUserDto user) {
        alerts.deleteSubscription(user, sedeId);
    }

    @PostMapping("/availability")
    public ResponseEntity<VenueAlertService.AvailabilityWatchDto> createAvailabilityWatch(
            @RequestBody VenueAlertService.CreateAvailabilityWatchRequest request,
            @RequestAttribute("auth.user") AuthUserDto user) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(alerts.createAvailabilityWatch(user, request));
    }

    @PatchMapping("/availability/{id}")
    public VenueAlertService.AvailabilityWatchDto toggleAvailabilityWatch(
            @PathVariable String id,
            @RequestBody VenueAlertService.ToggleAvailabilityWatchRequest request,
            @RequestAttribute("auth.user") AuthUserDto user) {
        if (request == null || request.activa() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica si la alerta queda activa.");
        }
        return alerts.toggleAvailabilityWatch(user, parseUuid(id), request.activa());
    }

    @DeleteMapping("/availability/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAvailabilityWatch(
            @PathVariable String id,
            @RequestAttribute("auth.user") AuthUserDto user) {
        alerts.deleteAvailabilityWatch(user, parseUuid(id));
    }

    @PatchMapping("/notifications/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(
            @PathVariable String id,
            @RequestAttribute("auth.user") AuthUserDto user) {
        alerts.markNotificationRead(user, parseUuid(id));
    }

    @PostMapping("/notifications/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead(@RequestAttribute("auth.user") AuthUserDto user) {
        alerts.markAllNotificationsRead(user);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> error(ResponseStatusException ex) {
        String msg = ex.getReason() != null && !ex.getReason().isBlank() ? ex.getReason() : "Error en solicitud de alertas";
        return ResponseEntity.status(ex.getStatusCode()).body(new ErrorResponse(msg));
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw == null ? "" : raw.trim());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador de alerta inválido.");
        }
    }
}
