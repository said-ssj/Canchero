package pe.canchero.backend.service;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Evidencia explícita de revisión en fixtures de autorización; no existe en el código productivo. */
final class OwnerApprovalTestSupport {
    private OwnerApprovalTestSupport() {}
    static void approve(JdbcTemplate jdbc, UUID... owners) {
        jdbc.execute("""
            create table if not exists public.verificacion_dueno_solicitud (
                id_solicitud uuid primary key, id_usuario uuid not null, estado varchar(30), id_sede integer,
                revisado_por uuid, revisado_en timestamp with time zone, proxima_reverificacion_en timestamp with time zone,
                checklist_capa1_identidad boolean, checklist_capa2_local boolean, checklist_capa3_cancha boolean,
                checklist_capa4_cobro boolean, checklist_capa5_jurada boolean, videollamada_estado varchar(30),
                titular_coincide boolean, declaracion_jurada_aceptada boolean
            )
            """);
        for (UUID owner : owners) jdbc.update("""
            insert into public.verificacion_dueno_solicitud values(?,?,'VERIFICADA',1,?,?,?,true,true,true,true,true,'COMPLETADA',true,true)
            """, UUID.randomUUID(),owner,UUID.randomUUID(),OffsetDateTime.now(),OffsetDateTime.now().plusYears(1));
    }
}
