package pe.canchero.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.LegalDocumentResponse;
import pe.canchero.backend.web.dto.TermsResponse;
import pe.canchero.backend.web.dto.UpdateLegalDocumentRequest;
import pe.canchero.backend.web.dto.UpdateTermsRequest;

import java.sql.Timestamp;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.UUID;

@Service
public class TermsService extends JdbcSupport {
    private static final Logger log = LoggerFactory.getLogger(TermsService.class);

    public TermsService(JdbcTemplate jdbc) {
        super(jdbc);
        ensureTablesExist();
    }

    private void ensureTablesExist() {
        try {
            // Tabla para términos y condiciones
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

            Integer countTerms = jdbc.queryForObject("SELECT count(*) FROM public.terminos_condiciones WHERE id = 1", Integer.class);
            if (countTerms == null || countTerms == 0) {
                jdbc.update("""
                    INSERT INTO public.terminos_condiciones (id, version, contenido, actualizado_en)
                    VALUES (1, '2026-11-28', '', now())
                    ON CONFLICT (id) DO NOTHING
                """);
            }

            // Tabla general para documentos legales (términos y políticas de privacidad)
            jdbc.execute("""
                CREATE TABLE IF NOT EXISTS public.documento_legal (
                    tipo varchar(30) PRIMARY KEY,
                    version varchar(50) NOT NULL,
                    contenido text NOT NULL,
                    actualizado_en timestamptz NOT NULL DEFAULT now(),
                    actualizado_por uuid REFERENCES public.usuario(id_usuario)
                )
            """);

            // Seed para terminos y privacidad si no existen
            jdbc.update("""
                INSERT INTO public.documento_legal (tipo, version, contenido, actualizado_en)
                VALUES ('terminos', '2026-11-28', '', now())
                ON CONFLICT (tipo) DO NOTHING
            """);
            jdbc.update("""
                INSERT INTO public.documento_legal (tipo, version, contenido, actualizado_en)
                VALUES ('privacidad', '2026-11-28', '', now())
                ON CONFLICT (tipo) DO NOTHING
            """);
        } catch (Exception e) {
            log.warn("No se pudo inicializar la tabla de documentos legales: {}", e.getMessage());
        }
    }

    private String normalizeDocType(String tipo) {
        String t = tipo == null ? "" : tipo.trim().toLowerCase(Locale.ROOT);
        if ("terminos".equals(t) || "terms".equals(t)) return "terminos";
        if ("privacidad".equals(t) || "privacy".equals(t)) return "privacidad";
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tipo de documento no válido. Use 'terminos' o 'privacidad'");
    }

    public LegalDocumentResponse getDocument(String rawTipo) {
        String tipo = normalizeDocType(rawTipo);
        try {
            return jdbc.query("""
                SELECT d.tipo, d.version, d.contenido, d.actualizado_en,
                       coalesce(u.nombre, 'Sistema') as autor_nombre
                FROM public.documento_legal d
                LEFT JOIN public.usuario u ON u.id_usuario = d.actualizado_por
                WHERE d.tipo = ?
            """, (rs, rowNum) -> {
                Timestamp ts = rs.getTimestamp("actualizado_en");
                OffsetDateTime odt = ts != null ? ts.toInstant().atOffset(ZoneOffset.UTC) : OffsetDateTime.now(ZoneOffset.UTC);
                return new LegalDocumentResponse(
                        rs.getString("tipo"),
                        rs.getString("version"),
                        rs.getString("contenido"),
                        odt,
                        rs.getString("autor_nombre")
                );
            }, tipo).stream().findFirst().orElse(new LegalDocumentResponse(tipo, "2026-11-28", "", OffsetDateTime.now(ZoneOffset.UTC), "Sistema"));
        } catch (Exception e) {
            log.error("Error al obtener documento legal {}", tipo, e);
            return new LegalDocumentResponse(tipo, "2026-11-28", "", OffsetDateTime.now(ZoneOffset.UTC), "Sistema");
        }
    }

    @Transactional
    public LegalDocumentResponse updateDocument(String rawTipo, UpdateLegalDocumentRequest request, AuthUserDto actor) {
        if (actor == null || !Roles.isSuperAdmin(actor.rol())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el rol superadmin puede editar documentos legales");
        }

        String tipo = normalizeDocType(rawTipo);

        UUID actorId = null;
        if (actor.id() != null && !actor.id().isBlank()) {
            try {
                actorId = UUID.fromString(actor.id());
            } catch (IllegalArgumentException ignored) {
            }
        }

        jdbc.update("""
            INSERT INTO public.documento_legal (tipo, version, contenido, actualizado_en, actualizado_por)
            VALUES (?, ?, ?, now(), ?)
            ON CONFLICT (tipo) DO UPDATE SET
                version = EXCLUDED.version,
                contenido = EXCLUDED.contenido,
                actualizado_en = now(),
                actualizado_por = EXCLUDED.actualizado_por
        """, tipo, request.version().trim(), request.contenido(), actorId);

        // Si es terminos, mantener sincronizada la tabla terminos_condiciones por compatibilidad
        if ("terminos".equals(tipo)) {
            try {
                jdbc.update("""
                    INSERT INTO public.terminos_condiciones (id, version, contenido, actualizado_en, actualizado_por)
                    VALUES (1, ?, ?, now(), ?)
                    ON CONFLICT (id) DO UPDATE SET
                        version = EXCLUDED.version,
                        contenido = EXCLUDED.contenido,
                        actualizado_en = now(),
                        actualizado_por = EXCLUDED.actualizado_por
                """, request.version().trim(), request.contenido(), actorId);
            } catch (Exception ignored) {}
        }

        return getDocument(tipo);
    }

    public TermsResponse getTerms() {
        LegalDocumentResponse doc = getDocument("terminos");
        return new TermsResponse(doc.version(), doc.contenido(), doc.actualizadoEn(), doc.actualizadoPor());
    }

    @Transactional
    public TermsResponse updateTerms(UpdateTermsRequest request, AuthUserDto actor) {
        LegalDocumentResponse updated = updateDocument("terminos",
                new UpdateLegalDocumentRequest(request.contenido(), request.version()), actor);
        return new TermsResponse(updated.version(), updated.contenido(), updated.actualizadoEn(), updated.actualizadoPor());
    }
}
