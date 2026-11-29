package pe.canchero.backend.service.files;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import pe.canchero.backend.service.CommunitySafetyService;
import pe.canchero.backend.service.Roles;
import pe.canchero.backend.service.files.FileDomainModels.FileContext;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.util.UUID;

/**
 * Control de acceso en servidor por contexto de archivo (chat, publicación o trámite de verificación).
 * Los documentos sensibles (DNI, selfie, contratos) solo son accesibles para rol administrador (superadmin).
 */
@Component
public class FileAccessPolicy {

    private final JdbcTemplate jdbc;

    public FileAccessPolicy(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void assertCanUpload(AuthUserDto user, FileContext context, String resourceId) {
        UUID userId = parseUuid(user.id(), "Usuario inválido");
        requireActiveUser(userId);

        switch (context) {
            case PUBLIC_IMAGE -> { /* Publicación explícita de una imagen por una cuenta activa. */ }
            case CHAT_MESSAGE -> {
                if (resourceId == null || resourceId.isBlank()) {
                    throw new FileRejectionException(
                            HttpStatus.BAD_REQUEST,
                            "CHAT_RESOURCE_REQUIRED",
                            "Debes indicar la conversación del chat para adjuntar archivos");
                }
                UUID conversationId = parseUuid(resourceId, "Conversación inválida");
                requireTable(
                        "public.chat_conversacion",
                        "Los chats todavía no están habilitados en este entorno");
                requireChatMemberAndNotBlocked(conversationId, userId);
                new CommunitySafetyService(jdbc).requireWritable(userId);
            }
            case COMMUNITY_POST -> {
                new CommunitySafetyService(jdbc).requireWritable(userId);
                if (resourceId != null && !resourceId.isBlank()) {
                    UUID postId = parseUuid(resourceId, "Publicación inválida");
                    requireTable(
                            "public.publicacion_perfil",
                            "Las publicaciones todavía no están habilitadas en este entorno");
                    Boolean ownsActivePost =
                            jdbc.queryForObject(
                                    "select exists(select 1 from public.publicacion_perfil where id_publicacion=? and id_usuario=? and estado='A')",
                                    Boolean.class,
                                    postId,
                                    userId);
                    if (!Boolean.TRUE.equals(ownsActivePost)) {
                        throw new FileRejectionException(
                                HttpStatus.FORBIDDEN,
                                "POST_ACCESS_DENIED",
                                "No puedes adjuntar archivos a una publicación que no te pertenece");
                    }
                }
            }
            case OWNER_VERIFICATION -> {
                if (resourceId != null && !resourceId.isBlank()) {
                    // En Fase 2 el resourceId opcional identifica al trámite propio o al propio usuario; Fase 3 lo enlazará con solicitud de sede.
                    if (isUuid(resourceId)
                            && !userId.toString().equalsIgnoreCase(resourceId.trim())
                            && !Roles.isSuperAdmin(user.rol())) {
                        // Permitir UUID de borrador generado para el propio flujo cuando no pertenece a otro usuario registrado.
                        Boolean otherUser =
                                jdbc.queryForObject(
                                        "select exists(select 1 from public.usuario where id_usuario=? and id_usuario<>?)",
                                        Boolean.class,
                                        UUID.fromString(resourceId.trim()),
                                        userId);
                        if (Boolean.TRUE.equals(otherUser)) {
                            throw new FileRejectionException(
                                    HttpStatus.FORBIDDEN,
                                    "VERIFICATION_ACCESS_DENIED",
                                    "No tienes permisos sobre el trámite indicado");
                        }
                    }
                }
            }
        }
    }

    public void assertCanAccess(
            AuthUserDto viewer,
            FileContext context,
            UUID ownerId,
            String resourceId,
            boolean sensitive) {
        UUID viewerId = parseUuid(viewer.id(), "Usuario inválido");
        requireActiveUser(viewerId);

        if (sensitive || context == FileContext.OWNER_VERIFICATION) {
            if (!Roles.isSuperAdmin(viewer.rol())) {
                throw new FileRejectionException(
                        HttpStatus.FORBIDDEN,
                        "SENSITIVE_ADMIN_ONLY",
                        "Solo un administrador autorizado puede acceder a documentos sensibles");
            }
            return;
        }

        switch (context) {
            case PUBLIC_IMAGE -> { return; }
            case CHAT_MESSAGE -> {
                if (resourceId == null || resourceId.isBlank()) {
                    throw new FileRejectionException(
                            HttpStatus.FORBIDDEN, "CHAT_ACCESS_DENIED", "Acceso denegado");
                }
                UUID conversationId = parseUuid(resourceId, "Conversación inválida");
                requireChatMemberAndNotBlocked(conversationId, viewerId);
            }
            case COMMUNITY_POST -> {
                if (viewerId.equals(ownerId) || Roles.isSuperAdmin(viewer.rol())) {
                    return;
                }
                if (resourceId == null || resourceId.isBlank()) {
                    throw new FileRejectionException(
                            HttpStatus.FORBIDDEN,
                            "DRAFT_POST_PRIVATE",
                            "El archivo de borrador aún no está publicado");
                }
                if (new CommunitySafetyService(jdbc).blocked(viewerId, ownerId)) {
                    throw new FileRejectionException(
                            HttpStatus.FORBIDDEN,
                            "USER_BLOCKED",
                            "No tienes acceso a esta publicación");
                }
                if (tableExists("public.publicacion_perfil") && isUuid(resourceId)) {
                    Boolean activePost =
                            jdbc.queryForObject(
                                    "select exists(select 1 from public.publicacion_perfil where id_publicacion=? and id_usuario=? and estado='A')",
                                    Boolean.class,
                                    UUID.fromString(resourceId.trim()),
                                    ownerId);
                    if (!Boolean.TRUE.equals(activePost)) {
                        throw new FileRejectionException(
                                HttpStatus.NOT_FOUND,
                                "POST_NOT_FOUND",
                                "La publicación asociada ya no está disponible");
                    }
                }
            }
            case OWNER_VERIFICATION -> {
                // Ya validado arriba como fail-closed solo para administrador.
            }
        }
    }

    public void assertCanDelete(
            AuthUserDto actor, UUID ownerId, boolean sensitive, String currentStatus) {
        UUID actorId = parseUuid(actor.id(), "Usuario inválido");
        if (Roles.isSuperAdmin(actor.rol())) {
            return;
        }
        if (!actorId.equals(ownerId)) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN,
                    "DELETE_ACCESS_DENIED",
                    "No tienes permisos para eliminar este archivo");
        }
        if (sensitive && "limpio".equals(currentStatus)) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN,
                    "SENSITIVE_RETENTION_LOCKED",
                    "Los documentos sensibles verificados solo pueden eliminarse mediante administración o política de retención");
        }
    }

    private void requireActiveUser(UUID userId) {
        Boolean active =
                jdbc.queryForObject(
                        "select exists(select 1 from public.usuario where id_usuario=? and estado='A')",
                        Boolean.class,
                        userId);
        if (!Boolean.TRUE.equals(active)) {
            throw new FileRejectionException(
                    HttpStatus.UNAUTHORIZED, "USER_INACTIVE", "Tu cuenta no está activa");
        }
    }

    private void requireChatMemberAndNotBlocked(UUID conversationId, UUID userId) {
        UUID peer =
                jdbc.query(
                                """
                                select case when c.usuario_a=? then c.usuario_b else c.usuario_a end
                                from public.chat_conversacion c
                                join public.chat_miembro m using(id_conversacion)
                                where c.id_conversacion=? and m.id_usuario=?
                                """,
                                (rs, row) -> rs.getObject(1, UUID.class),
                                userId,
                                conversationId,
                                userId)
                        .stream()
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new FileRejectionException(
                                                HttpStatus.FORBIDDEN,
                                                "CHAT_ACCESS_DENIED",
                                                "No perteneces a esta conversación"));
        Boolean blocked =
                jdbc.queryForObject(
                        """
                        select exists(
                            select 1 from public.chat_bloqueo
                            where (id_usuario=? and id_bloqueado=?)
                               or (id_usuario=? and id_bloqueado=?)
                        )
                        """,
                        Boolean.class,
                        userId,
                        peer,
                        peer,
                        userId);
        if (Boolean.TRUE.equals(blocked)) {
            throw new FileRejectionException(
                    HttpStatus.FORBIDDEN,
                    "CHAT_BLOCKED",
                    "No tienes permisos para operar archivos en una conversación bloqueada");
        }
    }

    private boolean tableExists(String tableName) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject("select to_regclass(?) is not null", Boolean.class, tableName));
    }

    private void requireTable(String tableName, String unavailableMsg) {
        if (!tableExists(tableName)) {
            throw new FileRejectionException(HttpStatus.SERVICE_UNAVAILABLE, "SCHEMA_UNAVAILABLE", unavailableMsg);
        }
    }

    private static UUID parseUuid(String raw, String message) {
        try {
            return UUID.fromString(raw.trim());
        } catch (Exception ex) {
            throw new FileRejectionException(HttpStatus.BAD_REQUEST, "INVALID_UUID", message);
        }
    }

    private static boolean isUuid(String raw) {
        try {
            UUID.fromString(raw.trim());
            return true;
        } catch (Exception ex) {
            return false;
        }
    }
}
