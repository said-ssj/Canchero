package pe.canchero.backend.service;

import java.time.Instant;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * El rol almacenado no sustituye la aprobación antifraude del superadministrador para cuentas nuevas.
 * Las cuentas preexistentes (creadas antes de la fecha de corte) están exentas de la verificación obligatoria.
 */
public final class OwnerApprovalPolicy {
    /**
     * Fecha de corte de introducción del sistema de verificación de dueños (29 de noviembre de 2026 15:52:35 UTC-5).
     * Toda cuenta registrada antes de esta fecha es considerada cuenta ya creada/preexistente.
     */
    public static final Instant CUTOFF_DATE = Instant.parse("2026-11-29T20:52:35Z");

    private OwnerApprovalPolicy() {}

    static boolean hasApplication(JdbcTemplate jdbc, UUID userId) {
        Integer tables = jdbc.queryForObject("""
            select count(*) from information_schema.tables
            where lower(table_schema)='public' and lower(table_name)='verificacion_dueno_solicitud'
            """, Integer.class);
        if (tables == null || tables == 0) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from public.verificacion_dueno_solicitud where id_usuario=?)",
                Boolean.class, userId));
    }

    /**
     * Determina si la cuenta es preexistente (creada antes de la fecha de corte).
     * Si no se puede determinar la fecha de creación (columna ausente o null), se asume no exenta.
     */
    public static boolean isLegacyAccount(JdbcTemplate jdbc, UUID userId) {
        try {
            var dates = jdbc.queryForList(
                    "select feccre from public.usuario where id_usuario=?",
                    java.sql.Timestamp.class,
                    userId
            );
            if (!dates.isEmpty() && dates.getFirst() != null) {
                return dates.getFirst().toInstant().isBefore(CUTOFF_DATE);
            }
        } catch (Exception ignored) {
            // Esquemas de pruebas o tablas sin columna feccre
        }
        return false;
    }

    public static boolean approved(JdbcTemplate jdbc, UUID userId) {
        if (isLegacyAccount(jdbc, userId)) {
            return true;
        }

        Integer tables = jdbc.queryForObject("""
            select count(*) from information_schema.tables
            where lower(table_schema)='public' and lower(table_name)='verificacion_dueno_solicitud'
            """, Integer.class);
        if (tables == null || tables == 0) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
            select exists (
                select 1 from public.verificacion_dueno_solicitud
                where id_usuario=? and estado='VERIFICADA' and id_sede is not null
                  and revisado_por is not null and revisado_en is not null
                  and checklist_capa1_identidad and checklist_capa2_local
                  and checklist_capa3_cancha and checklist_capa4_cobro and checklist_capa5_jurada
                  and videollamada_estado='COMPLETADA' and titular_coincide
                  and declaracion_jurada_aceptada
                  and proxima_reverificacion_en > current_timestamp
            )
            """, Boolean.class, userId));
    }

    public static boolean unapprovedStoredOwner(JdbcTemplate jdbc, UUID userId) {
        if (isLegacyAccount(jdbc, userId)) {
            return false;
        }

        var roles = jdbc.queryForList("""
            select r.nombre from public.usuario u join public.rol r on r.id_rol=u.id_rol
            where u.id_usuario=?
            """, String.class, userId);
        return !roles.isEmpty() && Roles.isOwner(roles.getFirst()) && !approved(jdbc, userId);
    }
}
