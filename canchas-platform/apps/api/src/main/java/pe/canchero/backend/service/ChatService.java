package pe.canchero.backend.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.sql.Timestamp;
import java.util.*;

@Service
public class ChatService {
    private static final int MAX_ATTACHMENTS_PER_MESSAGE = 5;

    private final JdbcTemplate jdbc;
    private final SecureFileService secureFiles;

    @Autowired
    public ChatService(JdbcTemplate jdbc, ObjectProvider<SecureFileService> secureFiles) {
        this.jdbc = jdbc;
        this.secureFiles = secureFiles == null ? null : secureFiles.getIfAvailable();
    }

    public ChatService(JdbcTemplate jdbc) {
        this(jdbc, (SecureFileService) null);
    }

    ChatService(JdbcTemplate jdbc, SecureFileService secureFiles) {
        this.jdbc = jdbc;
        this.secureFiles = secureFiles;
    }

    public record Conversation(
            String id,
            String peerId,
            String name,
            String photo,
            String lastMessage,
            String updatedAt,
            int unread,
            boolean blockedByMe,
            boolean canSend,
            String handle,
            boolean following,
            boolean incomingRequest,
            boolean outgoingRequest,
            boolean restrictedProfile) {
        public Conversation(
                String id,
                String peerId,
                String name,
                String photo,
                String lastMessage,
                String updatedAt,
                int unread,
                boolean blockedByMe,
                boolean canSend) {
            this(
                    id,
                    peerId,
                    name,
                    photo,
                    lastMessage,
                    updatedAt,
                    unread,
                    blockedByMe,
                    canSend,
                    null,
                    false,
                    false,
                    false,
                    false);
        }
    }

    public record Contact(String id, String name, String photo, String handle) {}

    public record Attachment(
            String id,
            String mimeType,
            String extension,
            long sizeBytes,
            Integer widthPx,
            Integer heightPx,
            String scanStatus) {}

    public record ChatPreferences(boolean readReceiptsEnabled) {}

    public record MessageInfo(
            String id,
            String status,
            String sentAt,
            String deliveredAt,
            String seenAt,
            boolean readReceiptsVisible,
            boolean deletedForEveryone,
            int attachmentCount) {}

    public record Message(
            String id,
            String conversationId,
            String authorId,
            String text,
            String createdAt,
            String requestId,
            String status,
            String deliveredAt,
            String seenAt,
            boolean canDeleteForEveryone,
            boolean deletedForEveryone,
            List<Attachment> attachments) {
        public Message(
                String id,
                String conversationId,
                String authorId,
                String text,
                String createdAt,
                String requestId) {
            this(
                    id,
                    conversationId,
                    authorId,
                    text,
                    createdAt,
                    requestId,
                    "enviado",
                    createdAt,
                    null,
                    true,
                    false,
                    List.of());
        }
    }

    public record MessagePage(List<Message> items, boolean hasMore) {}

    private boolean follows(UUID one, UUID two) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from seguimiento_perfil where id_seguidor=? and id_seguido=?)",
                        Boolean.class,
                        one,
                        two));
    }

    public List<Contact> contacts(AuthUserDto user, String q) {
        if (q != null && q.length() > 80)
            throw error(HttpStatus.BAD_REQUEST, "Usa una búsqueda de hasta 80 caracteres");
        UUID me = actor(user);
        String pattern =
                "%"
                        + Objects.toString(q, "")
                                .strip()
                                .toLowerCase(Locale.ROOT)
                                .replace("\\", "\\\\")
                                .replace("%", "\\%")
                                .replace("_", "\\_")
                        + "%";
        return jdbc.query(
                """
                  select u.id_usuario,concat_ws(' ',u.nombre,u.apellido),p.foto,pc.identificador
                  from seguimiento_perfil f join usuario u on u.id_usuario=f.id_seguido
                  left join perfil_jugador p on p.id_usuario=u.id_usuario left join perfil_comunidad pc on pc.id_usuario=u.id_usuario
                  where f.id_seguidor=? and u.estado='A'
                    and not exists(select 1 from chat_bloqueo b where (b.id_usuario=? and b.id_bloqueado=u.id_usuario) or (b.id_usuario=u.id_usuario and b.id_bloqueado=?))
                    and (lower(concat_ws(' ',u.nombre,u.apellido)) like ? or pc.identificador like ?)
                  order by u.nombre,u.id_usuario limit 50
                  """,
                (r, n) -> new Contact(r.getString(1), r.getString(2), r.getString(3), r.getString(4)),
                me,
                me,
                me,
                pattern,
                pattern);
    }

    private UUID actor(AuthUserDto user) {
        return UUID.fromString(user.id());
    }

    private void schema() {
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select to_regclass('public.chat_conversacion') is not null", Boolean.class)))
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "Los mensajes todavía no están habilitados");
    }

    private boolean hasEnhancedSchema() {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select to_regclass('public.chat_mensaje_adjunto') is not null", Boolean.class));
    }

    private void active(UUID id) {
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from public.usuario where id_usuario=? and estado='A')",
                        Boolean.class,
                        id))) throw error(HttpStatus.NOT_FOUND, "Usuario no disponible");
    }

    private void lockPair(UUID first, UUID second) {
        // Mismo orden/lock para abrir, bloquear, enviar, leer y eliminar; evita carreras.
        String pair =
                first.toString().compareTo(second.toString()) < 0
                        ? first + ":" + second
                        : second + ":" + first;
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?,0))", (rs, row) -> true, pair);
    }

    private boolean blocked(UUID one, UUID two) {
        return Boolean.TRUE.equals(
                jdbc.queryForObject(
                        """
                    select exists(select 1 from public.chat_bloqueo where
                      (id_usuario=? and id_bloqueado=?) or (id_usuario=? and id_bloqueado=?))
                    """,
                        Boolean.class,
                        one,
                        two,
                        two,
                        one));
    }

    private UUID member(UUID conversation, UUID user) {
        return jdbc.query(
                        """
                    select case when c.usuario_a=? then c.usuario_b else c.usuario_a end
                    from public.chat_conversacion c join public.chat_miembro m using(id_conversacion)
                    where c.id_conversacion=? and m.id_usuario=?
                    """,
                        (rs, row) -> rs.getObject(1, UUID.class),
                        user,
                        conversation,
                        user)
                .stream()
                .findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Conversación no disponible"));
    }

    public ChatPreferences getPreferences(AuthUserDto user) {
        schema();
        UUID me = actor(user);
        active(me);
        if (!hasEnhancedSchema()) {
            return new ChatPreferences(true);
        }
        return new ChatPreferences(readReceiptsEnabled(me));
    }

    @Transactional
    public ChatPreferences updatePreferences(AuthUserDto user, boolean readReceiptsEnabled) {
        schema();
        UUID me = actor(user);
        active(me);
        if (!hasEnhancedSchema()) {
            return new ChatPreferences(true);
        }
        jdbc.update(
                """
                insert into public.chat_preferencia_usuario (id_usuario, confirmaciones_lectura, actualizada_en)
                values (?, ?, now())
                on conflict (id_usuario) do update
                    set confirmaciones_lectura = excluded.confirmaciones_lectura,
                        actualizada_en = now()
                """,
                me,
                readReceiptsEnabled);
        return new ChatPreferences(readReceiptsEnabled);
    }

    private boolean readReceiptsEnabled(UUID userId) {
        List<Boolean> pref =
                jdbc.query(
                        "select confirmaciones_lectura from public.chat_preferencia_usuario where id_usuario = ?",
                        (rs, n) -> rs.getBoolean(1),
                        userId);
        return pref.isEmpty() || Boolean.TRUE.equals(pref.getFirst());
    }

    private boolean readReceiptsVisible(UUID userA, UUID userB) {
        return readReceiptsEnabled(userA) && readReceiptsEnabled(userB);
    }

    @Transactional
    public List<Conversation> list(AuthUserDto user) {
        schema();
        UUID me = actor(user);
        if (hasEnhancedSchema()) {
            markDeliveredForUser(me);
        }
        return conversations(me, null);
    }

    private void markDeliveredForUser(UUID me) {
        List<UUID> touchedConversations =
                jdbc.query(
                        """
                        update public.chat_mensaje m
                        set entregado_en = coalesce(m.entregado_en, now())
                        from public.chat_conversacion c, public.chat_miembro mb
                        where m.id_conversacion = c.id_conversacion
                          and mb.id_conversacion = c.id_conversacion
                          and mb.id_usuario = ?
                          and m.id_autor <> ?
                          and m.entregado_en is null
                          and m.eliminado_para_todos_en is null
                          and (c.aceptada_en is not null or c.iniciador = mb.id_usuario or m.id_autor <> mb.id_usuario)
                        returning m.id_conversacion
                        """,
                        (rs, n) -> rs.getObject(1, UUID.class),
                        me,
                        me);
        for (UUID convId : new LinkedHashSet<>(touchedConversations)) {
            UUID peer =
                    jdbc.query(
                                    "select case when usuario_a=? then usuario_b else usuario_a end from public.chat_conversacion where id_conversacion=?",
                                    (rs, n) -> rs.getObject(1, UUID.class),
                                    me,
                                    convId)
                            .stream()
                            .findFirst()
                            .orElse(null);
            if (peer != null) {
                notifyPair(me, peer, convId);
            }
        }
    }

    private List<Conversation> conversations(UUID user, UUID only) {
        boolean suspended = new CommunitySafetyService(jdbc).status(user).restricted();
        if (!hasEnhancedSchema()) {
            return jdbc.query(
                    """
                select c.id_conversacion,u.id_usuario,trim(concat_ws(' ',u.nombre,u.apellido)) nombre,p.foto,
                       last.contenido,c.actualizada_en,pc.identificador,c.iniciador,c.aceptada_en,
                       exists(select 1 from seguimiento_perfil f where f.id_seguidor=m.id_usuario and f.id_seguido=u.id_usuario) following,
                       exists(select 1 from chat_bloqueo b where (b.id_usuario=m.id_usuario and b.id_bloqueado=u.id_usuario) or (b.id_usuario=u.id_usuario and b.id_bloqueado=m.id_usuario)) hidden,
                       exists(select 1 from chat_mensaje sent where sent.id_conversacion=c.id_conversacion and sent.id_autor=m.id_usuario) sent,
                       (select count(*) from public.chat_mensaje x where x.id_conversacion=c.id_conversacion
                           and x.id_autor<>? and x.id_mensaje>m.ultimo_leido) unread,
                       exists(select 1 from public.chat_bloqueo b where b.id_usuario=? and b.id_bloqueado=u.id_usuario) mine,
                       u.estado='A' and not exists(select 1 from public.chat_bloqueo b where
                           (b.id_usuario=? and b.id_bloqueado=u.id_usuario) or (b.id_usuario=u.id_usuario and b.id_bloqueado=?)) can_send
                from public.chat_miembro m join public.chat_conversacion c using(id_conversacion)
                join public.usuario u on u.id_usuario=case when c.usuario_a=? then c.usuario_b else c.usuario_a end
                left join public.perfil_jugador p on p.id_usuario=u.id_usuario
                left join public.perfil_comunidad pc on pc.id_usuario=u.id_usuario
                left join lateral (select contenido from public.chat_mensaje where id_conversacion=c.id_conversacion
                                   order by id_mensaje desc limit 1) last on true
                where m.id_usuario=? and (?::uuid is null or c.id_conversacion=?)
                  and (c.aceptada_en is not null or c.iniciador=m.id_usuario or exists(select 1 from chat_mensaje visible where visible.id_conversacion=c.id_conversacion))
                order by c.actualizada_en desc,c.id_conversacion limit 100
                """,
                    (rs, row) -> {
                        boolean hidden = rs.getBoolean("hidden"),
                                accepted = rs.getTimestamp("aceptada_en") != null;
                        boolean initiator = user.toString().equals(rs.getString("iniciador"));
                        return new Conversation(
                                rs.getString(1),
                                rs.getString(2),
                                hidden ? "Usuario Canchero" : rs.getString(3),
                                hidden ? null : rs.getString(4),
                                rs.getString(5),
                                rs.getString(6),
                                rs.getInt("unread"),
                                rs.getBoolean("mine"),
                                !suspended
                                        && rs.getBoolean("can_send")
                                        && (accepted || initiator && !rs.getBoolean("sent")),
                                hidden ? null : rs.getString("identificador"),
                                !hidden && rs.getBoolean("following"),
                                !hidden && !accepted && !initiator,
                                !hidden && !accepted && initiator,
                                hidden);
                    },
                    user,
                    user,
                    user,
                    user,
                    user,
                    user,
                    only,
                    only);
        }

        return jdbc.query(
                """
            select c.id_conversacion,u.id_usuario,trim(concat_ws(' ',u.nombre,u.apellido)) nombre,p.foto,
                   last.preview_text,c.actualizada_en,pc.identificador,c.iniciador,c.aceptada_en,
                   exists(select 1 from seguimiento_perfil f where f.id_seguidor=m.id_usuario and f.id_seguido=u.id_usuario) following,
                   exists(select 1 from chat_bloqueo b where (b.id_usuario=m.id_usuario and b.id_bloqueado=u.id_usuario) or (b.id_usuario=u.id_usuario and b.id_bloqueado=m.id_usuario)) hidden,
                   exists(select 1 from chat_mensaje sent where sent.id_conversacion=c.id_conversacion and sent.id_autor=m.id_usuario) sent,
                   (select count(*) from public.chat_mensaje x
                       where x.id_conversacion=c.id_conversacion
                         and x.id_autor<>?
                         and x.id_mensaje>m.ultimo_leido
                         and x.eliminado_para_todos_en is null
                         and not exists(select 1 from public.chat_mensaje_oculto h where h.id_mensaje=x.id_mensaje and h.id_usuario=?)) unread,
                   exists(select 1 from public.chat_bloqueo b where b.id_usuario=? and b.id_bloqueado=u.id_usuario) mine,
                   u.estado='A' and not exists(select 1 from public.chat_bloqueo b where
                       (b.id_usuario=? and b.id_bloqueado=u.id_usuario) or (b.id_usuario=u.id_usuario and b.id_bloqueado=?)) can_send
            from public.chat_miembro m join public.chat_conversacion c using(id_conversacion)
            join public.usuario u on u.id_usuario=case when c.usuario_a=? then c.usuario_b else c.usuario_a end
            left join public.perfil_jugador p on p.id_usuario=u.id_usuario
            left join public.perfil_comunidad pc on pc.id_usuario=u.id_usuario
            left join lateral (
                select case
                           when lm.eliminado_para_todos_en is not null then 'Mensaje eliminado'
                           when char_length(btrim(lm.contenido)) > 0 then lm.contenido
                           when exists(select 1 from public.chat_mensaje_adjunto a where a.id_mensaje = lm.id_mensaje) then 'Archivo adjunto'
                           else lm.contenido
                       end as preview_text
                from public.chat_mensaje lm
                where lm.id_conversacion = c.id_conversacion
                  and not exists(select 1 from public.chat_mensaje_oculto h where h.id_mensaje = lm.id_mensaje and h.id_usuario = ?)
                order by lm.id_mensaje desc limit 1
            ) last on true
            where m.id_usuario=? and (?::uuid is null or c.id_conversacion=?)
              and (c.aceptada_en is not null or c.iniciador=m.id_usuario or exists(select 1 from chat_mensaje visible where visible.id_conversacion=c.id_conversacion))
            order by c.actualizada_en desc,c.id_conversacion limit 100
            """,
                (rs, row) -> {
                    boolean hidden = rs.getBoolean("hidden"),
                            accepted = rs.getTimestamp("aceptada_en") != null;
                    boolean initiator = user.toString().equals(rs.getString("iniciador"));
                    return new Conversation(
                            rs.getString(1),
                            rs.getString(2),
                            hidden ? "Usuario Canchero" : rs.getString(3),
                            hidden ? null : rs.getString(4),
                            rs.getString(5),
                            rs.getString(6),
                            rs.getInt("unread"),
                            rs.getBoolean("mine"),
                            !suspended
                                    && rs.getBoolean("can_send")
                                    && (accepted || initiator && !rs.getBoolean("sent")),
                            hidden ? null : rs.getString("identificador"),
                            !hidden && rs.getBoolean("following"),
                            !hidden && !accepted && !initiator,
                            !hidden && !accepted && initiator,
                            hidden);
                },
                user,
                user,
                user,
                user,
                user,
                user,
                user,
                user,
                only,
                only);
    }

    @Transactional
    public Conversation open(AuthUserDto user, UUID peer) {
        schema();
        UUID me = actor(user);
        active(me);
        active(peer);
        if (me.equals(peer)) throw error(HttpStatus.BAD_REQUEST, "Elige a otra persona");
        lockPair(me, peer);
        if (blocked(me, peer)) throw error(HttpStatus.FORBIDDEN, "No puedes iniciar esta conversación");
        new CommunitySafetyService(jdbc).requireWritable(me);
        UUID a = me.toString().compareTo(peer.toString()) < 0 ? me : peer,
                b = a.equals(me) ? peer : me;
        var existing =
                jdbc.query(
                        "select id_conversacion from chat_conversacion where usuario_a=? and usuario_b=?",
                        (r, n) -> r.getObject(1, UUID.class),
                        a,
                        b);
        if (!existing.isEmpty()) {
            if (follows(me, peer))
                jdbc.update(
                        "update chat_conversacion set iniciador=?,aceptada_en=case when ? then now() else null end where id_conversacion=? and iniciador is null and aceptada_en is null",
                        me,
                        follows(peer, me),
                        existing.getFirst());
            if (follows(me, peer) && follows(peer, me))
                jdbc.update(
                        "update chat_conversacion set aceptada_en=coalesce(aceptada_en,now()) where id_conversacion=?",
                        existing.getFirst());
            var visible = conversations(me, existing.getFirst());
            if (visible.isEmpty())
                throw error(HttpStatus.CONFLICT, "Todavía no hay mensajes en esta solicitud");
            return visible.getFirst();
        }
        if (!follows(me, peer))
            throw error(HttpStatus.FORBIDDEN, "Sigue a esta persona para enviarle una solicitud de mensaje");
        jdbc.query(
                "select pg_advisory_xact_lock(hashtextextended(?,4))", (r, n) -> true, me.toString());
        if (jdbc.queryForObject(
                        "select count(*) from chat_conversacion where iniciador=? and creada_en>now()-interval '1 day'",
                        Integer.class,
                        me)
                >= 10)
            throw error(HttpStatus.TOO_MANY_REQUESTS, "Alcanzaste el límite de nuevas solicitudes de hoy");
        UUID id =
                jdbc.queryForObject(
                        """
                    insert into public.chat_conversacion(usuario_a,usuario_b,iniciador,aceptada_en) values (?,?,?,case when ? then now() else null end)
                    on conflict(usuario_a,usuario_b) do update set usuario_a=excluded.usuario_a returning id_conversacion
                    """,
                        UUID.class,
                        a,
                        b,
                        me,
                        follows(peer, me));
        jdbc.update(
                "insert into public.chat_miembro(id_conversacion,id_usuario) values (?,?),(?,?) on conflict do nothing",
                id,
                a,
                id,
                b);
        return conversations(me, id).getFirst();
    }

    @Transactional
    public Conversation accept(AuthUserDto user, UUID id) {
        UUID me = actor(user), peer = member(id, me);
        lockPair(me, peer);
        active(me);
        active(peer);
        new CommunitySafetyService(jdbc).requireWritable(me);
        if (blocked(me, peer)) throw error(HttpStatus.FORBIDDEN, "Esta conversación no está disponible");
        UUID initiator =
                jdbc.queryForObject(
                        "select iniciador from chat_conversacion where id_conversacion=?", UUID.class, id);
        if (me.equals(initiator))
            throw error(HttpStatus.BAD_REQUEST, "Solo quien recibe la solicitud puede aceptarla");
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from chat_mensaje where id_conversacion=? and id_autor=?)",
                        Boolean.class,
                        id,
                        peer))) throw error(HttpStatus.CONFLICT, "La solicitud todavía no tiene un mensaje");
        jdbc.update(
                "insert into seguimiento_perfil(id_seguidor,id_seguido) values(?,?) on conflict do nothing",
                me,
                peer);
        jdbc.update(
                "update chat_conversacion set aceptada_en=coalesce(aceptada_en,now()) where id_conversacion=?",
                id);
        notifyPair(me, peer, id);
        return conversations(me, id).getFirst();
    }

    private void notifyPair(UUID me, UUID peer, UUID id) {
        for (UUID user : List.of(me, peer))
            jdbc.query(
                    "select realtime.send(jsonb_build_object('conversationId',?::text),'changed',?::text,true)",
                    (r, n) -> true,
                    id.toString(),
                    "chat-user:" + user);
    }

    @Transactional
    public MessagePage messages(AuthUserDto user, UUID id, Long before, Long after) {
        schema();
        UUID me = actor(user);
        UUID peer = member(id, me);
        if ((before != null && before <= 0)
                || (after != null && after <= 0)
                || (before != null && after != null))
            throw error(HttpStatus.BAD_REQUEST, "Cursor inválido");

        if (!hasEnhancedSchema()) {
            var rows =
                    jdbc.query(
                            """
                        select id_mensaje,id_conversacion,id_autor,contenido,creado_en,id_solicitud from public.chat_mensaje
                        where id_conversacion=? and (?::bigint is null or id_mensaje<?)
                          and (?::bigint is null or id_mensaje>?) order by id_mensaje
                        """
                                    + (after == null ? " desc" : " asc")
                                    + " limit 41",
                            (rs, row) ->
                                    new Message(
                                            rs.getString(1),
                                            rs.getString(2),
                                            rs.getString(3),
                                            rs.getString(4),
                                            rs.getTimestamp(5).toInstant().toString(),
                                            rs.getString(6)),
                            id,
                            before,
                            before,
                            after,
                            after);
            boolean more = rows.size() > 40;
            var page = new ArrayList<>(rows.subList(0, Math.min(40, rows.size())));
            if (after == null) Collections.reverse(page);
            return new MessagePage(page, more);
        }

        int deliveredCount =
                jdbc.update(
                        """
                        update public.chat_mensaje
                        set entregado_en = coalesce(entregado_en, now())
                        where id_conversacion = ?
                          and id_autor <> ?
                          and entregado_en is null
                          and eliminado_para_todos_en is null
                        """,
                        id,
                        me);
        if (deliveredCount > 0) {
            notifyPair(me, peer, id);
        }

        boolean receiptsVisible = readReceiptsVisible(me, peer);
        long peerLastRead = peerUltimoLeido(id, peer);

        var rows =
                jdbc.query(
                        """
                    select m.id_mensaje, m.id_conversacion, m.id_autor, m.contenido, m.creado_en,
                           m.id_solicitud, m.entregado_en, m.visto_en, m.eliminado_para_todos_en
                    from public.chat_mensaje m
                    where m.id_conversacion = ?
                      and not exists(select 1 from public.chat_mensaje_oculto h where h.id_mensaje = m.id_mensaje and h.id_usuario = ?)
                      and (?::bigint is null or m.id_mensaje < ?)
                      and (?::bigint is null or m.id_mensaje > ?)
                    order by m.id_mensaje
                    """
                                + (after == null ? " desc" : " asc")
                                + " limit 41",
                        (rs, row) -> {
                            long msgId = rs.getLong("id_mensaje");
                            UUID authorId = rs.getObject("id_autor", UUID.class);
                            String createdAt = rs.getTimestamp("creado_en").toInstant().toString();
                            String deliveredAt = toIsoOrNull(rs.getTimestamp("entregado_en"));
                            String rawSeenAt = toIsoOrNull(rs.getTimestamp("visto_en"));
                            boolean deletedAll = rs.getTimestamp("eliminado_para_todos_en") != null;
                            String status = computeStatus(deliveredAt, rawSeenAt, receiptsVisible);
                            boolean seenInDb = rawSeenAt != null || peerLastRead >= msgId;
                            boolean canDeleteAll = authorId.equals(me) && !deletedAll && !seenInDb;
                            return new Message(
                                    String.valueOf(msgId),
                                    rs.getString("id_conversacion"),
                                    authorId.toString(),
                                    deletedAll ? "" : Objects.toString(rs.getString("contenido"), ""),
                                    createdAt,
                                    rs.getString("id_solicitud"),
                                    status,
                                    deliveredAt,
                                    receiptsVisible ? rawSeenAt : null,
                                    canDeleteAll,
                                    deletedAll,
                                    List.of());
                        },
                        id,
                        me,
                        before,
                        before,
                        after,
                        after);

        boolean more = rows.size() > 40;
        List<Message> page = new ArrayList<>(rows.subList(0, Math.min(40, rows.size())));
        if (after == null) Collections.reverse(page);
        List<Message> hydrated = hydrateAttachments(page);
        return new MessagePage(hydrated, more);
    }

    @Transactional
    public Message send(AuthUserDto user, UUID id, String text, UUID requestId) {
        return send(user, id, text, requestId, List.of());
    }

    @Transactional
    public Message send(
            AuthUserDto user, UUID id, String text, UUID requestId, List<UUID> attachmentIds) {
        schema();
        UUID me = actor(user), peer = member(id, me);
        boolean enhanced = hasEnhancedSchema();
        List<UUID> cleanAttachmentIds =
                attachmentIds == null
                        ? List.of()
                        : attachmentIds.stream().filter(Objects::nonNull).distinct().toList();

        String content = text == null ? "" : text.strip();
        if (requestId == null || content.codePointCount(0, content.length()) > 4000) {
            throw error(HttpStatus.BAD_REQUEST, "Escribe un mensaje de hasta 4000 caracteres");
        }
        if (enhanced) {
            if (cleanAttachmentIds.size() > MAX_ATTACHMENTS_PER_MESSAGE) {
                throw error(
                        HttpStatus.BAD_REQUEST,
                        "Puedes adjuntar como máximo " + MAX_ATTACHMENTS_PER_MESSAGE + " archivos por mensaje");
            }
            if (content.isEmpty() && cleanAttachmentIds.isEmpty()) {
                throw error(
                        HttpStatus.BAD_REQUEST, "Escribe un mensaje o adjunta al menos un archivo");
            }
        } else {
            if (!cleanAttachmentIds.isEmpty()) {
                throw error(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "Los adjuntos de chat todavía no están habilitados");
            }
            if (content.isEmpty()) {
                throw error(HttpStatus.BAD_REQUEST, "Escribe un mensaje de 1 a 4000 caracteres");
            }
        }

        lockPair(me, peer);
        active(me);
        active(peer);
        if (blocked(me, peer))
            throw error(HttpStatus.FORBIDDEN, "Esta conversación no permite nuevos mensajes");
        new CommunitySafetyService(jdbc).requireWritable(me);
        jdbc.query(
                "select pg_advisory_xact_lock(hashtextextended(?,1))", (rs, row) -> true, me.toString());

        var previous =
                jdbc.query(
                        """
                    select id_mensaje,id_conversacion,id_autor,contenido,creado_en,id_solicitud
                    from public.chat_mensaje where id_autor=? and id_solicitud=?
                    """,
                        (rs, row) ->
                                new Message(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getString(3),
                                        rs.getString(4),
                                        rs.getTimestamp(5).toInstant().toString(),
                                        rs.getString(6)),
                        me,
                        requestId);
        if (!previous.isEmpty()) {
            Message old = previous.getFirst();
            if (!old.conversationId().equals(id.toString()) || !old.text().equals(content))
                throw error(HttpStatus.CONFLICT, "Ese envío ya corresponde a otro mensaje");
            return enhanced ? hydrateAttachments(List.of(old)).getFirst() : old;
        }

        var state = conversations(me, id).getFirst();
        if (!state.canSend())
            throw error(
                    HttpStatus.CONFLICT,
                    "Ya enviaste tu solicitud. Espera a que la otra persona te siga para continuar.");
        if (state.outgoingRequest() && !follows(me, peer))
            throw error(HttpStatus.FORBIDDEN, "Debes seguir a esta persona para enviar la solicitud");

        // Serializa la cuota por autor, incluso cuando escribe a varias personas simultáneamente.
        if (jdbc.queryForObject(
                        "select count(*) from public.chat_mensaje where id_autor=? and creado_en>now()-interval '1 minute'",
                        Integer.class,
                        me)
                >= 30)
            throw error(HttpStatus.TOO_MANY_REQUESTS, "Espera un momento antes de enviar más mensajes");

        if (enhanced && !cleanAttachmentIds.isEmpty()) {
            validateChatAttachments(me, id, cleanAttachmentIds);
        }

        Message created =
                jdbc.queryForObject(
                        """
                    insert into public.chat_mensaje(id_conversacion,id_autor,id_solicitud,contenido) values (?,?,?,?)
                    returning id_mensaje,id_conversacion,id_autor,contenido,creado_en,id_solicitud
                    """,
                        (rs, row) ->
                                new Message(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getString(3),
                                        rs.getString(4),
                                        rs.getTimestamp(5).toInstant().toString(),
                                        rs.getString(6)),
                        id,
                        me,
                        requestId,
                        content);

        if (enhanced && created != null && !cleanAttachmentIds.isEmpty()) {
            long msgId = Long.parseLong(created.id());
            for (int i = 0; i < cleanAttachmentIds.size(); i++) {
                jdbc.update(
                        "insert into public.chat_mensaje_adjunto (id_mensaje, id_archivo, orden) values (?, ?, ?)",
                        msgId,
                        cleanAttachmentIds.get(i),
                        i);
            }
            return hydrateAttachments(List.of(created)).getFirst();
        }
        return created;
    }

    private void validateChatAttachments(UUID me, UUID conversationId, List<UUID> attachmentIds) {
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select to_regclass('public.archivo_seguro') is not null", Boolean.class))) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "El servicio de archivos no está disponible");
        }
        for (UUID fileId : attachmentIds) {
            List<Map<String, Object>> rows =
                    jdbc.queryForList(
                            """
                            select id_propietario, contexto, id_recurso, estado
                            from public.archivo_seguro
                            where id_archivo = ?
                            """,
                            fileId);
            if (rows.isEmpty()) {
                throw error(HttpStatus.BAD_REQUEST, "Uno de los archivos adjuntos no existe");
            }
            Map<String, Object> f = rows.getFirst();
            UUID owner = (UUID) f.get("id_propietario");
            String ctx = Objects.toString(f.get("contexto"), "");
            String resource = Objects.toString(f.get("id_recurso"), "");
            String estado = Objects.toString(f.get("estado"), "");

            if (!me.equals(owner) || !"CHAT_MESSAGE".equals(ctx) || !conversationId.toString().equals(resource)) {
                throw error(HttpStatus.FORBIDDEN, "No tienes permiso para adjuntar este archivo en la conversación");
            }
            if (!"limpio".equals(estado)) {
                throw error(HttpStatus.CONFLICT, "Uno de los archivos aún está en verificación o fue rechazado");
            }
            Boolean alreadyUsed =
                    jdbc.queryForObject(
                            "select exists(select 1 from public.chat_mensaje_adjunto where id_archivo = ?)",
                            Boolean.class,
                            fileId);
            if (Boolean.TRUE.equals(alreadyUsed)) {
                throw error(HttpStatus.CONFLICT, "Este archivo ya fue enviado en otro mensaje");
            }
        }
    }

    @Transactional
    public void read(AuthUserDto user, UUID id, long through) {
        schema();
        UUID me = actor(user);
        UUID peer = member(id, me);
        if (through <= 0
                || !Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from public.chat_mensaje where id_conversacion=? and id_mensaje=?)",
                                Boolean.class,
                                id,
                                through))) throw error(HttpStatus.BAD_REQUEST, "Mensaje no disponible");

        boolean enhanced = hasEnhancedSchema();
        if (enhanced) {
            lockPair(me, peer);
        }

        jdbc.update(
                "update public.chat_miembro set ultimo_leido=greatest(ultimo_leido,?) where id_conversacion=? and id_usuario=?",
                through,
                id,
                me);

        if (enhanced) {
            int seenUpdated =
                    jdbc.update(
                            """
                            update public.chat_mensaje
                            set entregado_en = coalesce(entregado_en, now()),
                                visto_en = coalesce(visto_en, now())
                            where id_conversacion = ?
                              and id_autor <> ?
                              and id_mensaje <= ?
                              and visto_en is null
                            """,
                            id,
                            me,
                            through);
            if (seenUpdated > 0) {
                notifyPair(me, peer, id);
            }
        }
    }

    @Transactional
    public Message deleteForEveryone(
            AuthUserDto user, UUID conversationId, long messageId, String clientIp, String userAgent) {
        schema();
        if (!hasEnhancedSchema()) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "La eliminación avanzada aún no está habilitada");
        }
        UUID me = actor(user);
        UUID peer = member(conversationId, me);
        active(me);
        lockPair(me, peer);

        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        """
                        select id_mensaje, id_autor, contenido, creado_en, id_solicitud,
                               entregado_en, visto_en, eliminado_para_todos_en
                        from public.chat_mensaje
                        where id_conversacion = ? and id_mensaje = ?
                        for update
                        """,
                        conversationId,
                        messageId);
        if (rows.isEmpty()) {
            throw error(HttpStatus.NOT_FOUND, "Mensaje no encontrado");
        }
        Map<String, Object> row = rows.getFirst();
        UUID authorId = (UUID) row.get("id_autor");
        if (!me.equals(authorId)) {
            throw error(HttpStatus.FORBIDDEN, "Solo el autor puede eliminar este mensaje para todos");
        }

        boolean receiptsVisible = readReceiptsVisible(me, peer);
        if (row.get("eliminado_para_todos_en") != null) {
            return new Message(
                    String.valueOf(messageId),
                    conversationId.toString(),
                    authorId.toString(),
                    "",
                    ((Timestamp) row.get("creado_en")).toInstant().toString(),
                    row.get("id_solicitud").toString(),
                    computeStatus(toIsoOrNull((Timestamp) row.get("entregado_en")), toIsoOrNull((Timestamp) row.get("visto_en")), receiptsVisible),
                    toIsoOrNull((Timestamp) row.get("entregado_en")),
                    receiptsVisible ? toIsoOrNull((Timestamp) row.get("visto_en")) : null,
                    false,
                    true,
                    List.of());
        }

        long peerLastRead = peerUltimoLeido(conversationId, peer);
        if (row.get("visto_en") != null || peerLastRead >= messageId) {
            throw error(
                    HttpStatus.CONFLICT,
                    "Este mensaje ya fue visto por el destinatario y no puede eliminarse para todos");
        }

        List<UUID> attachedFileIds =
                jdbc.queryForList(
                        "select id_archivo from public.chat_mensaje_adjunto where id_mensaje = ?",
                        UUID.class,
                        messageId);
        jdbc.update("delete from public.chat_mensaje_adjunto where id_mensaje = ?", messageId);
        jdbc.update(
                """
                update public.chat_mensaje
                set contenido = '',
                    eliminado_para_todos_en = now(),
                    eliminado_para_todos_por = ?
                where id_conversacion = ? and id_mensaje = ?
                """,
                me,
                conversationId,
                messageId);

        if (secureFiles != null) {
            for (UUID fileId : attachedFileIds) {
                secureFiles.deleteFile(
                        user,
                        clientIp == null || clientIp.isBlank() ? "127.0.0.1" : clientIp,
                        userAgent == null ? "chat-delete" : userAgent,
                        fileId,
                        "Mensaje eliminado para todos");
            }
        }

        notifyPair(me, peer, conversationId);

        String deliveredAt = toIsoOrNull((Timestamp) row.get("entregado_en"));
        return new Message(
                String.valueOf(messageId),
                conversationId.toString(),
                authorId.toString(),
                "",
                ((Timestamp) row.get("creado_en")).toInstant().toString(),
                row.get("id_solicitud").toString(),
                computeStatus(deliveredAt, null, receiptsVisible),
                deliveredAt,
                null,
                false,
                true,
                List.of());
    }

    @Transactional
    public void deleteForMe(AuthUserDto user, UUID conversationId, long messageId) {
        schema();
        if (!hasEnhancedSchema()) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "La eliminación individual aún no está habilitada");
        }
        UUID me = actor(user);
        member(conversationId, me);
        Boolean exists =
                jdbc.queryForObject(
                        "select exists(select 1 from public.chat_mensaje where id_conversacion = ? and id_mensaje = ?)",
                        Boolean.class,
                        conversationId,
                        messageId);
        if (!Boolean.TRUE.equals(exists)) {
            throw error(HttpStatus.NOT_FOUND, "Mensaje no encontrado");
        }
        jdbc.update(
                """
                insert into public.chat_mensaje_oculto (id_mensaje, id_usuario)
                values (?, ?)
                on conflict (id_mensaje, id_usuario) do nothing
                """,
                messageId,
                me);
    }

    public MessageInfo messageInfo(AuthUserDto user, UUID conversationId, long messageId) {
        schema();
        if (!hasEnhancedSchema()) {
            throw error(HttpStatus.SERVICE_UNAVAILABLE, "Información de mensaje aún no disponible");
        }
        UUID me = actor(user);
        UUID peer = member(conversationId, me);
        boolean receiptsVisible = readReceiptsVisible(me, peer);

        List<Map<String, Object>> rows =
                jdbc.queryForList(
                        """
                        select m.id_mensaje, m.creado_en, m.entregado_en, m.visto_en, m.eliminado_para_todos_en,
                               (select count(*)::int from public.chat_mensaje_adjunto a where a.id_mensaje = m.id_mensaje) as attachment_count
                        from public.chat_mensaje m
                        where m.id_conversacion = ?
                          and m.id_mensaje = ?
                          and not exists(select 1 from public.chat_mensaje_oculto h where h.id_mensaje = m.id_mensaje and h.id_usuario = ?)
                        """,
                        conversationId,
                        messageId,
                        me);
        if (rows.isEmpty()) {
            throw error(HttpStatus.NOT_FOUND, "Mensaje no encontrado");
        }
        Map<String, Object> r = rows.getFirst();
        String sentAt = ((Timestamp) r.get("creado_en")).toInstant().toString();
        String deliveredAt = toIsoOrNull((Timestamp) r.get("entregado_en"));
        String rawSeenAt = toIsoOrNull((Timestamp) r.get("visto_en"));
        boolean deletedAll = r.get("eliminado_para_todos_en") != null;
        int attachmentCount = ((Number) r.get("attachment_count")).intValue();

        return new MessageInfo(
                String.valueOf(messageId),
                computeStatus(deliveredAt, rawSeenAt, receiptsVisible),
                sentAt,
                deliveredAt,
                receiptsVisible ? rawSeenAt : null,
                receiptsVisible,
                deletedAll,
                attachmentCount);
    }

    private long peerUltimoLeido(UUID conversationId, UUID peer) {
        List<Long> res =
                jdbc.query(
                        "select ultimo_leido from public.chat_miembro where id_conversacion = ? and id_usuario = ?",
                        (rs, n) -> rs.getLong(1),
                        conversationId,
                        peer);
        return res.isEmpty() ? 0L : res.getFirst();
    }

    private List<Message> hydrateAttachments(List<Message> messages) {
        if (messages.isEmpty()) return messages;
        List<Long> msgIds = messages.stream().map(m -> Long.parseLong(m.id())).toList();
        String placeholders = String.join(",", Collections.nCopies(msgIds.size(), "?"));
        Map<String, List<Attachment>> byMessage = new HashMap<>();
        jdbc.query(
                """
                select a.id_mensaje, f.id_archivo, f.mime_real, f.extension_real, f.tamano_real_bytes,
                       f.ancho_px, f.alto_px, f.estado
                from public.chat_mensaje_adjunto a
                join public.archivo_seguro f on f.id_archivo = a.id_archivo
                where a.id_mensaje in (""" + placeholders + """
                )
                  and f.estado = 'limpio'
                order by a.id_mensaje, a.orden
                """,
                rs -> {
                    String msgId = String.valueOf(rs.getLong(1));
                    Integer width = rs.getObject(6) != null ? rs.getInt(6) : null;
                    Integer height = rs.getObject(7) != null ? rs.getInt(7) : null;
                    Attachment att =
                            new Attachment(
                                    rs.getObject(2, UUID.class).toString(),
                                    rs.getString(3),
                                    rs.getString(4),
                                    rs.getLong(5),
                                    width,
                                    height,
                                    rs.getString(8));
                    byMessage.computeIfAbsent(msgId, k -> new ArrayList<>()).add(att);
                },
                msgIds.toArray());

        return messages.stream()
                .map(
                        m ->
                                m.deletedForEveryone()
                                        ? m
                                        : new Message(
                                                m.id(),
                                                m.conversationId(),
                                                m.authorId(),
                                                m.text(),
                                                m.createdAt(),
                                                m.requestId(),
                                                m.status(),
                                                m.deliveredAt(),
                                                m.seenAt(),
                                                m.canDeleteForEveryone(),
                                                false,
                                                byMessage.getOrDefault(m.id(), List.of())))
                .toList();
    }

    private static String computeStatus(String deliveredAt, String seenAt, boolean receiptsVisible) {
        if (receiptsVisible && seenAt != null) return "visto";
        if (deliveredAt != null) return "entregado";
        return "enviado";
    }

    private static String toIsoOrNull(Timestamp ts) {
        return ts == null ? null : ts.toInstant().toString();
    }

    @Transactional
    public void block(AuthUserDto user, UUID peer, boolean enabled) {
        schema();
        UUID me = actor(user);
        active(peer);
        if (me.equals(peer)) throw error(HttpStatus.BAD_REQUEST, "No puedes bloquearte a ti mismo");
        lockPair(me, peer);
        if (enabled) {
            jdbc.update(
                    "insert into public.chat_bloqueo(id_usuario,id_bloqueado) values (?,?) on conflict do nothing",
                    me,
                    peer);
            jdbc.update(
                    "delete from seguimiento_perfil where (id_seguidor=? and id_seguido=?) or (id_seguidor=? and id_seguido=?)",
                    me,
                    peer,
                    peer,
                    me);
        } else
            jdbc.update(
                    "delete from public.chat_bloqueo where id_usuario=? and id_bloqueado=?", me, peer);
        var ids =
                jdbc.query(
                        "select id_conversacion from chat_conversacion where (usuario_a=? and usuario_b=?) or (usuario_a=? and usuario_b=?)",
                        (r, n) -> r.getObject(1, UUID.class),
                        me,
                        peer,
                        peer,
                        me);
        if (!ids.isEmpty()) notifyPair(me, peer, ids.getFirst());
    }

    public Map<String, Boolean> relationship(AuthUserDto user, UUID peer) {
        schema();
        return Map.of(
                "blockedByMe",
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from public.chat_bloqueo where id_usuario=? and id_bloqueado=?)",
                                Boolean.class,
                                actor(user),
                                peer)));
    }

    @Transactional
    public void report(AuthUserDto user, UUID id, String reason) {
        report(user, id, "otros", reason, false);
    }

    @Transactional
    public void report(AuthUserDto user, UUID id, String category, String reason, boolean block) {
        schema();
        UUID me = actor(user), peer = member(id, me);
        active(me);
        if (!Set.of("acoso", "spam", "estafa", "odio", "violencia", "sexual", "suplantacion", "otros")
                .contains(Objects.toString(category, "")))
            throw error(HttpStatus.BAD_REQUEST, "Selecciona un motivo del reporte");
        if (!"otros".equals(category) && (reason == null || reason.isBlank()))
            reason = category + " en la conversación";
        if ("otros".equals(category) && (reason == null || reason.strip().length() < 10))
            throw error(HttpStatus.BAD_REQUEST, "Describe el problema (al menos 10 caracteres)");
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from chat_mensaje where id_conversacion=? and id_autor=?)",
                        Boolean.class,
                        id,
                        peer)))
            throw error(
                    HttpStatus.BAD_REQUEST, "Solo puedes reportar una conversación en la que recibiste mensajes");
        lockPair(me, peer);
        jdbc.query(
                "select pg_advisory_xact_lock(hashtextextended(?,3))", (r, n) -> true, peer.toString());
        if (reason == null || reason.strip().length() < 5 || reason.length() > 1000)
            throw error(HttpStatus.BAD_REQUEST, "Describe el motivo del reporte (5 a 1000 caracteres)");
        jdbc.query(
                "select pg_advisory_xact_lock(hashtextextended(?,2))", (rs, row) -> true, me.toString());
        if (jdbc.queryForObject(
                        "select count(*) from public.chat_reporte where id_autor=? and creado_en>now()-interval '1 day'",
                        Integer.class,
                        me)
                >= 5) throw error(HttpStatus.TOO_MANY_REQUESTS, "Alcanzaste el límite de reportes de hoy");
        if (Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select exists(select 1 from chat_reporte where id_autor=? and id_reportado=? and (estado='pendiente' or creado_en>now()-interval '30 days'))",
                        Boolean.class,
                        me,
                        peer))) {
            if (block) block(user, peer, true);
            return;
        }
        boolean qualified =
                Boolean.TRUE.equals(
                        jdbc.queryForObject(
                                "select exists(select 1 from usuario u join perfil_jugador p on p.id_usuario=u.id_usuario where u.id_usuario=? and u.estado='A' and u.feccre<now()-interval '7 days' and length(btrim(coalesce(u.nombre,'')))>0 and length(btrim(coalesce(u.apellido,'')))>0)",
                                Boolean.class,
                                me));
        jdbc.update(
                "insert into public.chat_reporte(id_conversacion,id_autor,motivo,id_reportado,categoria,calificado) values (?,?,?,?,?,?)",
                id,
                me,
                reason.strip(),
                peer,
                category,
                qualified);
        if (block) block(user, peer, true);
        new CommunitySafetyService(jdbc).evaluate(peer);
    }

    private ResponseStatusException error(HttpStatus status, String text) {
        return new ResponseStatusException(status, text);
    }
}
