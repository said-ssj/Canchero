package pe.canchero.backend.service;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** El rol almacenado no sustituye la aprobación antifraude del superadministrador. */
public final class OwnerApprovalPolicy {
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

    public static boolean approved(JdbcTemplate jdbc, UUID userId) {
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
        var roles = jdbc.queryForList("""
            select r.nombre from public.usuario u join public.rol r on r.id_rol=u.id_rol
            where u.id_usuario=?
            """, String.class, userId);
        return !roles.isEmpty() && Roles.isOwner(roles.getFirst()) && !approved(jdbc, userId);
    }
}
