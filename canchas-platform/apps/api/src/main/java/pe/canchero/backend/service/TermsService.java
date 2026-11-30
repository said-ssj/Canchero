package pe.canchero.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.TermsResponse;
import pe.canchero.backend.web.dto.UpdateTermsRequest;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Service
public class TermsService extends JdbcSupport {
    private static final Logger log = LoggerFactory.getLogger(TermsService.class);

    public TermsService(JdbcTemplate jdbc) {
        super(jdbc);
        ensureTableExists();
    }

    private void ensureTableExists() {
        try {
            jdbc.execute("""
                CREATE TABLE IF NOT EXISTS public.terminos_condiciones (
                    id integer PRIMARY KEY DEFAULT 1,
                    version varchar(50) NOT NULL,
                    contenido text NOT NULL,
                    actualizado_en timestamptz NOT NULL DEFAULT now(),
                    actualizado_por uuid REFERENCES public.usuario(id_usuario),
                    CONSTRAINT single_row CHECK (id = 1)
                )
            """);

            Integer count = jdbc.queryForObject("SELECT count(*) FROM public.terminos_condiciones WHERE id = 1", Integer.class);
            if (count == null || count == 0) {
                jdbc.update("""
                    INSERT INTO public.terminos_condiciones (id, version, contenido, actualizado_en)
                    VALUES (1, '2026-11-28', '', now())
                    ON CONFLICT (id) DO NOTHING
                """);
            }
        } catch (Exception e) {
            log.warn("No se pudo inicializar la tabla de términos y condiciones: {}", e.getMessage());
        }
    }

    public TermsResponse getTerms() {
        try {
            return jdbc.query("""
                SELECT t.version, t.contenido, t.actualizado_en,
                       coalesce(u.nombre, 'Sistema') as autor_nombre
                FROM public.terminos_condiciones t
                LEFT JOIN public.usuario u ON u.id_usuario = t.actualizado_por
                WHERE t.id = 1
            """, (rs, rowNum) -> {
                Timestamp ts = rs.getTimestamp("actualizado_en");
                OffsetDateTime odt = ts != null ? ts.toInstant().atOffset(ZoneOffset.UTC) : OffsetDateTime.now(ZoneOffset.UTC);
                return new TermsResponse(
                        rs.getString("version"),
                        rs.getString("contenido"),
                        odt,
                        rs.getString("autor_nombre")
                );
            }).stream().findFirst().orElse(new TermsResponse("2026-11-28", "", OffsetDateTime.now(ZoneOffset.UTC), "Sistema"));
        } catch (Exception e) {
            log.error("Error al obtener términos y condiciones", e);
            return new TermsResponse("2026-11-28", "", OffsetDateTime.now(ZoneOffset.UTC), "Sistema");
        }
    }

    @Transactional
    public TermsResponse updateTerms(UpdateTermsRequest request, AuthUserDto actor) {
        if (actor == null || !Roles.isSuperAdmin(actor.rol())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el rol superadmin puede editar los términos y condiciones");
        }

        UUID actorId = null;
        if (actor.id() != null && !actor.id().isBlank()) {
            try {
                actorId = UUID.fromString(actor.id());
            } catch (IllegalArgumentException ignored) {
            }
        }

        jdbc.update("""
            INSERT INTO public.terminos_condiciones (id, version, contenido, actualizado_en, actualizado_por)
            VALUES (1, ?, ?, now(), ?)
            ON CONFLICT (id) DO UPDATE SET
                version = EXCLUDED.version,
                contenido = EXCLUDED.contenido,
                actualizado_en = now(),
                actualizado_por = EXCLUDED.actualizado_por
        """, request.version().trim(), request.contenido(), actorId);

        return getTerms();
    }
}
