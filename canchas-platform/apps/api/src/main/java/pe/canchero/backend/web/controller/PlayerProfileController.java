package pe.canchero.backend.web.controller;

import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.service.ProfileHandleService;
import pe.canchero.backend.web.dto.ErrorResponse;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/api/auth/profile")
public class PlayerProfileController {
    private final JdbcTemplate jdbc;

    private pe.canchero.backend.service.files.SecureFileService files;
    @org.springframework.beans.factory.annotation.Autowired
    public PlayerProfileController(JdbcTemplate jdbc, org.springframework.beans.factory.ObjectProvider<pe.canchero.backend.service.files.SecureFileService> provider) {
        this(jdbc);
        this.files = provider.getIfAvailable();
    }
    public PlayerProfileController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> error(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(new ErrorResponse(error.getReason()));
    }

    @GetMapping
    public Profile profile(@RequestAttribute("auth.user") AuthUserDto user) {
        return jdbc.queryForObject("""
                select u.nombre, u.apellido, u.telefono, p.direccion, p.foto,
                  p.id_usuario is not null and length(btrim(coalesce(u.nombre,'')))>0
                  and length(btrim(coalesce(u.apellido,'')))>0 and pc.identificador is not null, p.id_distrito,pc.identificador
                from public.usuario u left join public.perfil_jugador p on p.id_usuario = u.id_usuario
                left join public.perfil_comunidad pc on pc.id_usuario=u.id_usuario
                where u.id_usuario = ?
                """, (rs, row) -> new Profile(rs.getString(1), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getObject(7, Integer.class),rs.getString(8)), UUID.fromString(user.id()));
    }

    @PutMapping
    @Transactional
    public Profile save(@RequestAttribute("auth.user") AuthUserDto user, @RequestBody Profile input) {
        String nombre = field(input.nombre(), 80, true);
        String apellido = field(input.apellido(), 80, true);
        String telefono = field(input.telefono(), 20, false);
        String direccion = field(input.direccion(), 180, false);
        Integer districtId = input.idDistrito();
        if (districtId != null && !Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists (
                    select 1 from public.distrito d
                    join public.provincia p on p.id_provincia = d.id_provincia
                    join public.departamento dep on dep.id_departamento = p.id_departamento
                    where d.id_distrito = ? and d.estado = 'A' and p.estado = 'A' and dep.estado = 'A'
                )
                """, Boolean.class, districtId))) throw invalid();
        String foto = input.foto();
        if (foto != null && !foto.isEmpty()) {
            if (foto.startsWith("https://") || foto.startsWith("http://")) {
                if (foto.length() > 500) throw invalid();
            } else {
                String previous = profile(user).foto();
                if (!foto.equals(previous)) {
                    if (files == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "La revisión de imágenes no está disponible");
                    try { foto = files.sanitizeInlineImage(foto); }
                    catch (pe.canchero.backend.service.files.FileDomainModels.FileRejectionException ex) {
                        throw new ResponseStatusException(ex.status(), ex.getMessage());
                    }
                }
            }
        }
        if (!telefono.isEmpty() && !telefono.matches("[+0-9 ()-]{7,20}")) throw invalid();
        var handles = new ProfileHandleService(jdbc);
        String handle = input.handle() == null ? handles.state(user).handle() : input.handle();
        if (handle == null || handle.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Elige tu identificador de usuario con @");
        }
        handles.change(user, handle);
        int updated = jdbc.update("""
                update public.usuario
                set nombre = ?, apellido = ?, telefono = ?
                where id_usuario = ? and estado = 'A'
                """, nombre, apellido, telefono, UUID.fromString(user.id()));
        if (updated != 1) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        jdbc.update("""
                insert into public.perfil_jugador (id_usuario, direccion, foto, id_distrito) values (?, ?, ?, ?)
                on conflict (id_usuario) do update set direccion = excluded.direccion, foto = excluded.foto, id_distrito = excluded.id_distrito
                """, UUID.fromString(user.id()), direccion, foto, districtId);
        return profile(user);
    }

    private static String field(String value, int limit, boolean required) {
        String normalized = value == null ? "" : value.strip();
        if ((required && normalized.isEmpty()) || normalized.length() > limit) throw invalid();
        return normalized;
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Revisa los datos del perfil");
    }

    public record Profile(String nombre, String apellido, String telefono, String direccion, String foto,
                          boolean completo, Integer idDistrito, String handle) {
        public Profile(String nombre, String apellido, String telefono, String direccion, String foto,
                       boolean completo, Integer idDistrito) {
            this(nombre, apellido, telefono, direccion, foto, completo, idDistrito, null);
        }
    }
}
