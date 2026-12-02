package pe.canchero.backend.web.controller;

import org.springframework.http.HttpStatus;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.canchero.backend.service.VenueService;
import pe.canchero.backend.service.Roles;
import pe.canchero.backend.service.VenueAccessService;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.ErrorResponse;
import pe.canchero.backend.web.dto.VenueRequest;
import pe.canchero.backend.web.dto.VenueResponse;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/venues")
public class VenueController {

    private final VenueService data;
    private final VenueAccessService access;

    public VenueController(VenueService data, VenueAccessService access) {
        this.data = data;
        this.access = access;
    }

    @GetMapping
    public ResponseEntity<List<VenueResponse>> list(
            @RequestParam(required = false) String ciudad,
            @RequestParam(required = false) String distrito,
            @RequestParam(required = false) String deporte,
            @RequestParam(required = false) String fecha,
            @RequestParam(required = false) String hora) {
        return ResponseEntity.ok(data.listVenues(ciudad, distrito, deporte, fecha, hora));
    }

    @GetMapping("/featured")
    public ResponseEntity<List<VenueResponse>> featured(@RequestParam(defaultValue = "6") int limit) {
        return ResponseEntity.ok(data.listFeaturedVenues(limit));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> detail(@PathVariable String id) {
        return data.getVenue(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("Sede no encontrada")));
    }

    @PostMapping
    public ResponseEntity<VenueResponse> create(@RequestAttribute("auth.user") AuthUserDto user,
            @Valid @RequestBody VenueRequest request) {
        if (!Roles.isOwner(user.rol()) && !Roles.isSuperAdmin(user.rol())) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el propietario puede crear sedes");
        return ResponseEntity.status(HttpStatus.CREATED).body(data.createVenue(request, UUID.fromString(user.id())));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable int id, @RequestAttribute("auth.user") AuthUserDto user,
            @Valid @RequestBody VenueRequest request) {
        access.requireOwnedVenue(id, user);
        return data.updateVenue(String.valueOf(id), request)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("Sede no encontrada")));
    }

    public record OwnerRequest(String email) {}

    @PutMapping("/{id}/owner")
    public ResponseEntity<?> assignOwner(@PathVariable int id, @RequestAttribute("auth.user") AuthUserDto user,
            @RequestBody OwnerRequest request) {
        if (!Roles.isSuperAdmin(user.rol())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorResponse("Solo el administrador puede cambiar el dueño de una sede"));
        }
        return data.assignOwner(id, request == null ? null : request.email())
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("Sede no encontrada")));
    }

    public record VerificationRequest(boolean verificada) {}

    @PutMapping("/{id}/verification")
    public ResponseEntity<?> setVerification(@PathVariable int id, @RequestAttribute("auth.user") AuthUserDto user,
            @RequestBody VerificationRequest request) {
        if (!Roles.isSuperAdmin(user.rol())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(new ErrorResponse("Solo el superadministrador puede verificar sedes"));
        }
        return data.setVerification(id, request != null && request.verificada())
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElse(ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("Sede no encontrada")));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> delete(@PathVariable int id, @RequestAttribute("auth.user") AuthUserDto user) {
        access.requirePermission(id, user, "sede.eliminar");
        if (!data.deleteVenue(String.valueOf(id))) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse("Sede no encontrada"));
        }
        return ResponseEntity.noContent().build();
    }
}
