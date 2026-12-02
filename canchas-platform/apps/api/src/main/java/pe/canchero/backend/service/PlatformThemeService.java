package pe.canchero.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

/** Apariencia global de la plataforma (colores, tipografía y marca) que edita el superadmin. */
@Service
public class PlatformThemeService extends JdbcSupport {
    private static final Logger log = LoggerFactory.getLogger(PlatformThemeService.class);
    private static final Pattern HEX = Pattern.compile("^#[0-9a-fA-F]{6}$");
    /** Solo fuentes alojadas en el propio sitio o del sistema: nada de CDNs externos. */
    public static final List<String> FUENTES = List.of("jakarta", "outfit", "sistema", "serif");
    public static final Theme DEFAULT = new Theme("#27802d", "#f5821f", "jakarta", "Canchero", ".MVP");

    public record Theme(String colorPrimario, String colorAcento, String fuente, String nombreMarca, String sufijoMarca) {}

    public PlatformThemeService(JdbcTemplate jdbc) {
        super(jdbc);
        ensureTable();
    }

    private void ensureTable() {
        try {
            // Mismo patrón que documento_legal: tabla de una fila creada al arrancar.
            jdbc.execute("""
                CREATE TABLE IF NOT EXISTS public.plataforma_apariencia (
                    id integer PRIMARY KEY DEFAULT 1 CHECK (id = 1),
                    color_primario varchar(7) NOT NULL,
                    color_acento varchar(7) NOT NULL,
                    fuente varchar(20) NOT NULL,
                    nombre_marca varchar(40) NOT NULL,
                    sufijo_marca varchar(20) NOT NULL DEFAULT '',
                    actualizado_en timestamptz NOT NULL DEFAULT now(),
                    actualizado_por uuid REFERENCES public.usuario(id_usuario)
                )
            """);
        } catch (Exception e) {
            log.warn("No se pudo inicializar plataforma_apariencia: {}", e.getMessage());
        }
    }

    public Theme get() {
        try {
            return jdbc.query("""
                    select color_primario, color_acento, fuente, nombre_marca, sufijo_marca
                    from public.plataforma_apariencia where id = 1
                    """, (rs, i) -> new Theme(rs.getString(1), rs.getString(2), rs.getString(3),
                            rs.getString(4), rs.getString(5)))
                    .stream().findFirst().orElse(DEFAULT);
        } catch (Exception e) {
            // Si la tabla no existe la plataforma sigue con su tema por defecto.
            log.warn("No se pudo leer la apariencia: {}", e.getMessage());
            return DEFAULT;
        }
    }

    public Theme update(Theme request, AuthUserDto actor) {
        if (actor == null || !Roles.isSuperAdmin(actor.rol())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el superadministrador puede cambiar la apariencia");
        }
        Theme t = validate(request);
        jdbc.update("""
                insert into public.plataforma_apariencia
                    (id, color_primario, color_acento, fuente, nombre_marca, sufijo_marca, actualizado_en, actualizado_por)
                values (1, ?, ?, ?, ?, ?, now(), ?)
                on conflict (id) do update set color_primario = excluded.color_primario,
                    color_acento = excluded.color_acento, fuente = excluded.fuente,
                    nombre_marca = excluded.nombre_marca, sufijo_marca = excluded.sufijo_marca,
                    actualizado_en = now(), actualizado_por = excluded.actualizado_por
                """, t.colorPrimario(), t.colorAcento(), t.fuente(), t.nombreMarca(), t.sufijoMarca(),
                UUID.fromString(actor.id()));
        return get();
    }

    static Theme validate(Theme r) {
        if (r == null) throw bad("Envía la apariencia a guardar");
        String primario = color(r.colorPrimario(), "principal");
        String acento = color(r.colorAcento(), "de acento");
        // Los botones principales llevan texto blanco: exigimos contraste AA para texto grande (3:1).
        if (contrastWithWhite(primario) < 3.0) {
            throw bad("El color principal es muy claro: el texto blanco de los botones no se leería. Elige un tono más oscuro.");
        }
        String fuente = r.fuente() == null ? "" : r.fuente().trim().toLowerCase();
        if (!FUENTES.contains(fuente)) throw bad("Tipografía no permitida. Opciones: " + String.join(", ", FUENTES));
        String nombre = text(r.nombreMarca(), 40);
        if (nombre.isEmpty()) throw bad("El nombre de la marca es obligatorio");
        return new Theme(primario, acento, fuente, nombre, text(r.sufijoMarca(), 20));
    }

    private static String color(String value, String label) {
        String v = value == null ? "" : value.trim();
        if (!HEX.matcher(v).matches()) throw bad("El color " + label + " debe tener formato #RRGGBB");
        return v.toLowerCase();
    }

    /** Texto plano: se quitan los caracteres de control y de marcado HTML. */
    private static String text(String value, int max) {
        String v = value == null ? "" : value.replaceAll("[<>\"'`\\p{Cntrl}]", "").trim();
        if (v.length() > max) throw bad("Máximo " + max + " caracteres en los textos de marca");
        return v;
    }

    static double contrastWithWhite(String hex) {
        int rgb = Integer.parseInt(hex.substring(1), 16);
        double l = 0.2126 * channel((rgb >> 16) & 0xff) + 0.7152 * channel((rgb >> 8) & 0xff) + 0.0722 * channel(rgb & 0xff);
        return 1.05 / (l + 0.05);
    }

    private static double channel(int c) {
        double v = c / 255.0;
        return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
