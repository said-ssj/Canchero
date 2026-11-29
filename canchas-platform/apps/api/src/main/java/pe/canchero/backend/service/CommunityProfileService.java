package pe.canchero.backend.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.web.dto.AuthUserDto;

@Service
public class CommunityProfileService {
    private static final int MAX_ATTACHMENTS_PER_POST = 5;
    private static final int MAX_ALT_TEXT_LENGTH = 200;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final SecureFileService secureFiles;

    @Autowired
    public CommunityProfileService(
            JdbcTemplate jdbc, ObjectMapper json, ObjectProvider<SecureFileService> secureFiles) {
        this(jdbc, json, secureFiles == null ? null : secureFiles.getIfAvailable());
    }

    public CommunityProfileService(JdbcTemplate jdbc, ObjectMapper json) {
        this(jdbc, json, (SecureFileService) null);
    }

    CommunityProfileService(JdbcTemplate jdbc, ObjectMapper json, SecureFileService secureFiles) {
        this.jdbc = jdbc;
        this.json = json;
        this.secureFiles = secureFiles;
    }

    public record VenueItem(String id, String name, String address, String phone, String photo, String district, String city) {}
    public record ReviewItem(String venueId, String venueName, String author, int rating, String text, String date) {}
    public record AttachmentInput(UUID fileId, String altText) {}
    public record PostAttachment(
            String id,
            String mimeType,
            String extension,
            long sizeBytes,
            Integer widthPx,
            Integer heightPx,
            String altText,
            boolean image,
            String url,
            String srcSet,
            String webpSrcSet,
            String downloadUrl) {}
    public record Post(
            String id,
            String authorId,
            String text,
            List<String> photos,
            String createdAt,
            String updatedAt,
            List<PostAttachment> attachments) {
        public Post(String id, String authorId, String text, List<String> photos, String createdAt) {
            this(id, authorId, text, photos, createdAt, null, List.of());
        }
    }
    public record PostPage(List<Post> items, boolean hasMore) {}
    public record Settings(String biography,String whatsapp,String cover,String photo,boolean updatePhoto) {
        public Settings(String biography,String whatsapp,String cover){this(biography,whatsapp,cover,null,false);}
    }
    public record Owner(String id, String name, String photo) {}
    public record MutualFollower(String id, String name, String photo) {}
    public record ProfileSearchResult(String id,String name,String photo,String role,String handle) {}
    public Owner venueOwner(int venueId) {
        return jdbc.query("""
            select u.id_usuario, trim(concat_ws(' ',u.nombre,u.apellido)), p.foto
            from sede s join usuario u on u.id_usuario=s.id_dueno
            left join perfil_jugador p on p.id_usuario=u.id_usuario
            where s.id_sede=? and s.estado='A' and u.estado='A'
            """, (rs,row)->new Owner(rs.getString(1),rs.getString(2),rs.getString(3)),venueId).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND,"Dueño no encontrado"));
    }
    public Owner venueOwner(int venueId,AuthUserDto viewer){Owner owner=venueOwner(venueId);return new CommunitySafetyService(jdbc).blocked(viewer==null?null:UUID.fromString(viewer.id()),UUID.fromString(owner.id()))?new Owner(owner.id(),"Usuario Canchero",null):owner;}
    public record Profile(String id, String name, String photo, String role, String biography, String whatsapp, String cover,
            long followers, long following, long postCount, List<VenueItem> venues, long reviewCount, Double rating, List<ReviewItem> reviews,String handle,boolean restricted) {
        public Profile(String id,String name,String photo,String role,String biography,String whatsapp,String cover,long followers,long following,long postCount,List<VenueItem> venues,long reviewCount,Double rating,List<ReviewItem> reviews,String handle){this(id,name,photo,role,biography,whatsapp,cover,followers,following,postCount,venues,reviewCount,rating,reviews,handle,false);}
        public Profile(String id,String name,String photo,String role,String biography,String whatsapp,String cover,long followers,long following,long postCount,List<VenueItem> venues,long reviewCount,Double rating,List<ReviewItem> reviews){this(id,name,photo,role,biography,whatsapp,cover,followers,following,postCount,venues,reviewCount,rating,reviews,null);}
    }
    private void requireSchema() {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select to_regclass('public.perfil_comunidad') is not null and to_regclass('public.publicacion_perfil') is not null and to_regclass('public.seguimiento_perfil') is not null",Boolean.class)))
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"La comunidad aún no está habilitada");
    }
    private void requireUser(UUID id) {
        if (!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from usuario where id_usuario=? and estado='A')",Boolean.class,id)))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Perfil no encontrado");
    }
    public Profile profile(UUID id) {
        return profile(id,null);
    }
    public Profile profile(UUID id,AuthUserDto viewer) {
        requireSchema(); requireUser(id);
        if(new CommunitySafetyService(jdbc).blocked(viewer==null?null:UUID.fromString(viewer.id()),id))
            return new Profile(id.toString(),"Usuario Canchero",null,"","","",null,0,0,0,List.of(),0,null,List.of(),null,true);
        var base=jdbc.queryForMap("""
            select trim(concat_ws(' ',nullif(u.nombre,''),nullif(u.apellido,''))) as name,
                   p.foto, r.nombre as role, coalesce(pc.biografia,'') as bio,
                   coalesce(pc.whatsapp_publico,'') as whatsapp, pc.portada,pc.identificador
            from usuario u join rol r on r.id_rol=u.id_rol
            left join perfil_jugador p on p.id_usuario=u.id_usuario
            left join perfil_comunidad pc on pc.id_usuario=u.id_usuario
            where u.id_usuario=? and u.estado='A'
            """,id);
        // Strict ownership, including for platform administrators: never their global management scope.
        var venues=jdbc.query("""
            select s.id_sede,s.nombre,s.direccion,s.telefono,s.imagen_url,d.nombre as distrito,p.nombre as ciudad
            from sede s left join distrito d on d.id_distrito=s.id_distrito
            left join provincia p on p.id_provincia=d.id_provincia
            where s.id_dueno=? and s.estado='A' order by s.nombre,s.id_sede
            """,(rs,row)->new VenueItem(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7)),id);
        var stats=jdbc.queryForMap("""
            select count(*) as total,avg(r.puntuacion)::double precision as promedio
            from resena r join sede s on s.id_sede=r.id_sede
            where s.id_dueno=? and s.estado='A' and r.estado='A' and not r.es_sintetica
            """,id);
        var reviews=jdbc.query("""
            select s.id_sede,s.nombre,trim(concat_ws(' ',c.nombres,c.apellidos)),r.puntuacion,r.comentario,r.fecha_creacion
            from resena r join sede s on s.id_sede=r.id_sede join cliente c on c.id_cliente=r.id_cliente
            where s.id_dueno=? and s.estado='A' and r.estado='A' and not r.es_sintetica
            order by r.fecha_creacion desc,r.id_resena desc limit 20
            """,(rs,row)->new ReviewItem(rs.getString(1),rs.getString(2),rs.getString(3),rs.getInt(4),rs.getString(5),rs.getString(6)),id);
        return new Profile(id.toString(), Objects.toString(base.get("name"),"Usuario"), (String)base.get("foto"),
                !venues.isEmpty() || Roles.isOwner((String)base.get("role")) ? "Dueño" : "Jugador",
                (String)base.get("bio"),(String)base.get("whatsapp"),(String)base.get("portada"),
                count("select count(*) from seguimiento_perfil f join usuario u on u.id_usuario=f.id_seguidor where f.id_seguido=? and u.estado='A'",id),
                count("select count(*) from seguimiento_perfil f join usuario u on u.id_usuario=f.id_seguido where f.id_seguidor=? and u.estado='A'",id),
                count("select count(*) from publicacion_perfil where id_usuario=? and estado='A'",id),venues,
                ((Number)stats.get("total")).longValue(), stats.get("promedio")==null ? null : ((Number)stats.get("promedio")).doubleValue(),reviews,(String)base.get("identificador"));
    }
    private long count(String sql,UUID id) { return Objects.requireNonNull(jdbc.queryForObject(sql,Long.class,id)); }
    public PostPage posts(UUID id,int page) {
        return posts(id,page,null);
    }
    public PostPage posts(UUID id,int page,AuthUserDto viewer) {
        requireSchema(); requireUser(id);
        UUID viewerId = parseViewerId(viewer);
        if(new CommunitySafetyService(jdbc).blocked(viewerId,id))return new PostPage(List.of(),false);
        if (page<0 || page>500) throw invalid("Página inválida");
        boolean withUpdatedAt = hasUpdatedAtColumn();
        String sql = withUpdatedAt
                ? "select id_publicacion,id_usuario,texto,fotos::text,creado_en,actualizado_en from publicacion_perfil where id_usuario=? and estado='A' order by creado_en desc,id_publicacion desc limit 11 offset ?"
                : "select id_publicacion,id_usuario,texto,fotos::text,creado_en,null::timestamptz as actualizado_en from publicacion_perfil where id_usuario=? and estado='A' order by creado_en desc,id_publicacion desc limit 11 offset ?";
        record RawPostRow(UUID postId, String authorId, String text, List<String> photos, String createdAt, String updatedAt) {}
        var rawItems = jdbc.query(sql, (rs, row) -> {
            var updatedTs = rs.getObject(6, java.time.OffsetDateTime.class);
            return new RawPostRow(
                    rs.getObject(1, UUID.class),
                    rs.getString(2),
                    rs.getString(3),
                    photos(rs.getString(4)),
                    rs.getObject(5, java.time.OffsetDateTime.class).toString(),
                    updatedTs == null ? null : updatedTs.toString());
        }, id, page * 10);
        boolean more = rawItems.size() > 10;
        var pageRows = rawItems.stream().limit(10).toList();
        var attachmentsMap = fetchAttachmentsByPostIds(pageRows.stream().map(RawPostRow::postId).toList(), viewerId);
        var items = pageRows.stream()
                .map(r -> new Post(
                        r.postId().toString(),
                        r.authorId(),
                        r.text(),
                        r.photos(),
                        r.createdAt(),
                        r.updatedAt(),
                        attachmentsMap.getOrDefault(r.postId(), List.of())))
                .toList();
        return new PostPage(items, more);
    }
    private List<String> photos(String raw) { try {return json.readValue(raw,new TypeReference<List<String>>(){});} catch(Exception e){throw new IllegalStateException("No se pudieron leer las fotos");} }
    @Transactional
    public Post publish(AuthUserDto user,String text,List<String> photos) {
        return publish(user, text, photos, List.of());
    }
    @Transactional
    public Post publish(AuthUserDto user,String text,List<String> photos,List<AttachmentInput> attachmentInputs) {
        requireSchema(); UUID author=UUID.fromString(user.id()); requireUser(author);
        new CommunitySafetyService(jdbc).requireWritable(author);
        String content=text==null?"":text.strip();
        if(photos!=null && photos.stream().anyMatch(Objects::isNull)) throw invalid("Fotos inválidas");
        var images=photos==null?List.<String>of():List.copyOf(photos);
        var normalizedAttachments = normalizeAttachmentInputs(attachmentInputs);
        if(content.length()>2000 || (images.size()+normalizedAttachments.size())>MAX_ATTACHMENTS_PER_POST || (content.isBlank()&&images.isEmpty()&&normalizedAttachments.isEmpty())) {
            throw invalid("Agrega texto o hasta 5 adjuntos a tu publicación");
        }
        images = images.stream().map(this::inspectImage).toList();
        if(!normalizedAttachments.isEmpty()) {
            validatePostAttachmentFiles(author, normalizedAttachments, null);
        }
        String raw; try{raw=json.writeValueAsString(images);}catch(Exception e){throw invalid("Fotos inválidas");}
        UUID post=UUID.randomUUID();
        jdbc.update("insert into publicacion_perfil(id_publicacion,id_usuario,texto,fotos) values(?,?,?,?::jsonb)",post,author,content,raw);
        if(!normalizedAttachments.isEmpty()) {
            bindAttachmentsToPost(post, normalizedAttachments);
        }
        var createdAt = jdbc.queryForObject("select creado_en from publicacion_perfil where id_publicacion=?",(rs,row)->rs.getObject(1,java.time.OffsetDateTime.class).toString(),post);
        var hydratedAttachments = normalizedAttachments.isEmpty() ? List.<PostAttachment>of() : fetchAttachmentsByPostIds(List.of(post), author).getOrDefault(post, List.of());
        return new Post(post.toString(), author.toString(), content, images, createdAt, null, hydratedAttachments);
    }

    @Transactional
    public Post updatePost(AuthUserDto user, UUID postId, String text, List<AttachmentInput> attachmentInputs) {
        requireSchema();
        UUID author = UUID.fromString(user.id());
        requireUser(author);
        new CommunitySafetyService(jdbc).requireWritable(author);

        var postRow = jdbc.query(
                "select id_usuario, fotos::text, creado_en from publicacion_perfil where id_publicacion=? and estado='A' for update",
                (rs, row) -> Map.of(
                        "author", rs.getObject(1, UUID.class),
                        "fotos", photos(rs.getString(2)),
                        "createdAt", rs.getObject(3, java.time.OffsetDateTime.class).toString()),
                postId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada"));

        UUID postAuthor = (UUID) postRow.get("author");
        if (!author.equals(postAuthor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el autor puede editar esta publicación");
        }

        @SuppressWarnings("unchecked")
        List<String> existingPhotos = (List<String>) postRow.get("fotos");
        String createdAt = (String) postRow.get("createdAt");
        String content = text == null ? "" : text.strip();
        var normalizedAttachments = normalizeAttachmentInputs(attachmentInputs);
        if (content.length() > 2000
                || (existingPhotos.size() + normalizedAttachments.size()) > MAX_ATTACHMENTS_PER_POST
                || (content.isBlank() && existingPhotos.isEmpty() && normalizedAttachments.isEmpty())) {
            throw invalid("La publicación debe conservar texto o hasta 5 adjuntos");
        }

        if (hasAttachmentsSchema()) {
            List<UUID> currentFileIds = jdbc.queryForList(
                    "select id_archivo from public.publicacion_perfil_adjunto where id_publicacion=?",
                    UUID.class,
                    postId);
            if (!normalizedAttachments.isEmpty()) {
                validatePostAttachmentFiles(author, normalizedAttachments, postId);
            }
            Set<UUID> keepSet = new HashSet<>();
            for (var input : normalizedAttachments) {
                keepSet.add(input.fileId());
            }
            List<UUID> removedIds = currentFileIds.stream().filter(id -> !keepSet.contains(id)).toList();

            jdbc.update("delete from public.publicacion_perfil_adjunto where id_publicacion=?", postId);
            if (!normalizedAttachments.isEmpty()) {
                bindAttachmentsToPost(postId, normalizedAttachments);
            }
            for (UUID removedId : removedIds) {
                deleteManagedFile(user, removedId, "Adjunto retirado al editar publicación");
            }
        } else if (!normalizedAttachments.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Adjuntos de publicaciones aún no habilitados");
        }

        if (hasUpdatedAtColumn()) {
            jdbc.update("update publicacion_perfil set texto=?, actualizado_en=now() where id_publicacion=?", content, postId);
        } else {
            jdbc.update("update publicacion_perfil set texto=? where id_publicacion=?", content, postId);
        }

        String updatedAt = hasUpdatedAtColumn()
                ? jdbc.queryForObject("select actualizado_en from publicacion_perfil where id_publicacion=?",
                        (rs, row) -> {
                            var ts = rs.getObject(1, java.time.OffsetDateTime.class);
                            return ts == null ? null : ts.toString();
                        }, postId)
                : null;
        var hydratedAttachments = fetchAttachmentsByPostIds(List.of(postId), author).getOrDefault(postId, List.of());
        return new Post(postId.toString(), author.toString(), content, existingPhotos, createdAt, updatedAt, hydratedAttachments);
    }

    @Transactional
    public void deletePost(AuthUserDto user,UUID post) {
        requireSchema();
        UUID actor = UUID.fromString(user.id());
        UUID postAuthor = jdbc.query(
                "select id_usuario from publicacion_perfil where id_publicacion=? and estado='A' for update",
                (rs, row) -> rs.getObject(1, UUID.class),
                post).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Publicación no encontrada"));
        if (!actor.equals(postAuthor)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo el autor puede eliminar esta publicación");
        }

        List<UUID> linkedFiles = hasAttachmentsSchema()
                ? jdbc.queryForList("select id_archivo from public.publicacion_perfil_adjunto where id_publicacion=?", UUID.class, post)
                : List.of();

        jdbc.update("update publicacion_perfil set estado='I' where id_publicacion=?", post);
        if (hasAttachmentsSchema() && !linkedFiles.isEmpty()) {
            jdbc.update("delete from public.publicacion_perfil_adjunto where id_publicacion=?", post);
            for (UUID fileId : linkedFiles) {
                deleteManagedFile(user, fileId, "Publicación eliminada por su autor");
            }
        }
    }

    private UUID parseViewerId(AuthUserDto viewer) {
        if (viewer == null || viewer.id() == null || viewer.id().isBlank()) return null;
        try { return UUID.fromString(viewer.id().trim()); }
        catch (Exception ex) { return null; }
    }

    private boolean hasAttachmentsSchema() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select to_regclass('public.publicacion_perfil_adjunto') is not null and to_regclass('public.archivo_seguro') is not null",
                Boolean.class));
    }

    private boolean hasUpdatedAtColumn() {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists(select 1 from information_schema.columns where table_schema='public' and table_name='publicacion_perfil' and column_name='actualizado_en')",
                Boolean.class));
    }

    private List<AttachmentInput> normalizeAttachmentInputs(List<AttachmentInput> raw) {
        if (raw == null || raw.isEmpty()) return List.of();
        List<AttachmentInput> normalized = new ArrayList<>(raw.size());
        Set<UUID> seen = new HashSet<>();
        for (AttachmentInput item : raw) {
            if (item == null || item.fileId() == null) {
                throw invalid("Adjunto inválido");
            }
            if (!seen.add(item.fileId())) {
                throw invalid("No puedes adjuntar el mismo archivo dos veces en la publicación");
            }
            String alt = item.altText() == null ? "" : item.altText().strip();
            if (alt.length() > MAX_ALT_TEXT_LENGTH) {
                throw invalid("El texto alternativo no puede superar " + MAX_ALT_TEXT_LENGTH + " caracteres");
            }
            normalized.add(new AttachmentInput(item.fileId(), alt));
        }
        return normalized;
    }

    private void validatePostAttachmentFiles(UUID author, List<AttachmentInput> inputs, UUID targetPostIdOrNull) {
        if (!hasAttachmentsSchema()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Adjuntos de publicaciones aún no habilitados");
        }
        String postIdStr = targetPostIdOrNull == null ? null : targetPostIdOrNull.toString();
        for (AttachmentInput input : inputs) {
            var rows = jdbc.queryForList(
                    "select id_propietario, contexto, estado, id_recurso from public.archivo_seguro where id_archivo=?",
                    input.fileId());
            if (rows.isEmpty()) {
                throw invalid("Archivo adjunto no encontrado");
            }
            var row = rows.getFirst();
            UUID ownerId = (UUID) row.get("id_propietario");
            String context = Objects.toString(row.get("contexto"), "");
            String state = Objects.toString(row.get("estado"), "");
            String resourceId = (String) row.get("id_recurso");
            if (!author.equals(ownerId)) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Solo puedes adjuntar archivos subidos por tu cuenta");
            }
            if (!"COMMUNITY_POST".equals(context) || !"limpio".equals(state)) {
                throw invalid("El archivo aún está en verificación o no es válido para publicaciones");
            }
            if (resourceId != null && !resourceId.isBlank() && (postIdStr == null || !postIdStr.equals(resourceId))) {
                throw invalid("Este archivo ya pertenece a otra publicación");
            }
        }
    }

    private void bindAttachmentsToPost(UUID postId, List<AttachmentInput> inputs) {
        String postIdStr = postId.toString();
        for (int i = 0; i < inputs.size(); i++) {
            AttachmentInput input = inputs.get(i);
            jdbc.update(
                    "update public.archivo_seguro set id_recurso=?, actualizado_en=now() where id_archivo=?",
                    postIdStr,
                    input.fileId());
            jdbc.update(
                    "insert into public.publicacion_perfil_adjunto(id_publicacion,id_archivo,orden,texto_alternativo) values(?,?,?,?)",
                    postId,
                    input.fileId(),
                    i,
                    input.altText());
        }
    }

    private void deleteManagedFile(AuthUserDto actor, UUID fileId, String reason) {
        if (secureFiles != null) {
            secureFiles.deleteFile(actor, "127.0.0.1", "community-post", fileId, reason);
            return;
        }
        jdbc.update(
                "update public.archivo_seguro set estado='eliminado', eliminado_en=now(), motivo_eliminacion=?, actualizado_en=now() where id_archivo=?",
                reason,
                fileId);
    }

    private Map<UUID, List<PostAttachment>> fetchAttachmentsByPostIds(List<UUID> postIds, UUID viewerIdOrNull) {
        if (postIds == null || postIds.isEmpty() || !hasAttachmentsSchema()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(postIds.size(), "?"));
        String sql = """
                select a.id_publicacion, f.id_archivo, f.mime_real, f.extension_real,
                       coalesce(f.tamano_real_bytes, f.tamano_declarado_bytes) as size_bytes,
                       f.ancho_px, f.alto_px, a.texto_alternativo
                from public.publicacion_perfil_adjunto a
                join public.archivo_seguro f on f.id_archivo = a.id_archivo
                where a.id_publicacion in (""" + placeholders + """
                ) and f.estado = 'limpio'
                order by a.id_publicacion, a.orden
                """;
        Map<UUID, List<PostAttachment>> result = new HashMap<>();
        jdbc.query(sql, rs -> {
            UUID pId = rs.getObject(1, UUID.class);
            UUID fId = rs.getObject(2, UUID.class);
            String mime = Objects.toString(rs.getString(3), "application/octet-stream");
            String ext = Objects.toString(rs.getString(4), "");
            long sizeBytes = rs.getLong(5);
            int wVal = rs.getInt(6);
            Integer w = rs.wasNull() ? null : wVal;
            int hVal = rs.getInt(7);
            Integer h = rs.wasNull() ? null : hVal;
            String alt = Objects.toString(rs.getString(8), "");
            boolean isImage = mime.startsWith("image/");
            String url;
            String srcSet = null;
            String webpSrcSet = null;
            String downloadUrl;
            if (secureFiles != null) {
                var urls = secureFiles.buildPostMediaUrls(fId, viewerIdOrNull, mime, ext, w);
                url = urls.url();
                srcSet = urls.srcSet();
                webpSrcSet = urls.webpSrcSet();
                downloadUrl = urls.downloadUrl();
            } else {
                url = "/api/files/" + fId + "/content";
                downloadUrl = url;
            }
            result.computeIfAbsent(pId, k -> new ArrayList<>()).add(
                    new PostAttachment(
                            fId.toString(),
                            mime,
                            ext,
                            sizeBytes,
                            w,
                            h,
                            alt,
                            isImage,
                            url,
                            srcSet,
                            webpSrcSet,
                            downloadUrl));
        }, postIds.toArray());
        return result;
    }
    @Transactional
    public Settings saveSettings(AuthUserDto user,Settings settings) {
        requireSchema(); UUID id=UUID.fromString(user.id()); requireUser(id);
        String bio=Objects.toString(settings.biography(),"").strip();
        String whatsapp=Objects.toString(settings.whatsapp(),"").replaceAll("[ ()+\\-]","");
        if(bio.length()>500 || (!whatsapp.isEmpty()&&!whatsapp.matches("[1-9][0-9]{9,14}"))) throw invalid("Revisa tu presentación y WhatsApp con código de país");
        String cover=settings.cover();
        if(cover!=null&&!cover.isBlank()) {
            String previous = jdbc.query("select portada from perfil_comunidad where id_usuario=?", rs -> rs.next() ? rs.getString(1) : null, id);
            if (!cover.equals(previous)) cover=inspectImage(cover);
        } else cover=null;
        jdbc.update("""
            insert into perfil_comunidad(id_usuario,biografia,whatsapp_publico,portada) values(?,?,?,?)
            on conflict(id_usuario) do update set biografia=excluded.biografia,whatsapp_publico=excluded.whatsapp_publico,portada=excluded.portada,actualizado_en=now()
            """,id,bio,whatsapp,cover);
        String photo=settings.photo();
        if(settings.updatePhoto()) {
            if(photo!=null && !photo.isBlank()) photo=inspectImage(photo); else photo=null;
            jdbc.update("insert into perfil_jugador(id_usuario,foto) values(?,?) on conflict(id_usuario) do update set foto=excluded.foto",id,photo);
        }
        return new Settings(bio,whatsapp,cover,photo,settings.updatePhoto());
    }
    public boolean following(AuthUserDto user,UUID target) {
        requireSchema(); requireUser(target);
        if(new CommunitySafetyService(jdbc).blocked(UUID.fromString(user.id()),target))return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from seguimiento_perfil where id_seguidor=? and id_seguido=?)",Boolean.class,UUID.fromString(user.id()),target));
    }
    public List<MutualFollower> mutualFollowers(AuthUserDto user, UUID target) {
        requireSchema(); requireUser(target);
        UUID viewer;
        try { viewer = UUID.fromString(user.id()); } catch (Exception e) { return List.of(); }
        if (viewer.equals(target)) return List.of();
        if(new CommunitySafetyService(jdbc).blocked(viewer,target))return List.of();
        return jdbc.query("""
            select u.id_usuario,
                   trim(concat_ws(' ', nullif(u.nombre,''), nullif(u.apellido,''))) as nombre,
                   p.foto
            from seguimiento_perfil f_target
            join seguimiento_perfil f_viewer on f_viewer.id_seguido = f_target.id_seguidor
            join usuario u on u.id_usuario = f_target.id_seguidor
            left join perfil_jugador p on p.id_usuario = u.id_usuario
            where f_target.id_seguido = ? and f_viewer.id_seguidor = ? and u.estado = 'A'
            order by u.nombre limit 10
            """, (rs, row) -> new MutualFollower(rs.getString(1), Objects.toString(rs.getString(2), "Usuario"), rs.getString(3)), target, viewer);
    }
    public List<ProfileSearchResult> searchProfiles(String query) {
        return searchProfiles(query,null);
    }
    public List<ProfileSearchResult> searchProfiles(String query,AuthUserDto viewer) {
        if(query==null || query.strip().length()<2)return List.of();requireSchema();
        String term=java.text.Normalizer.normalize(query.strip(),java.text.Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(Locale.ROOT).replaceFirst("^@","");
        String pattern="%"+term.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";
        boolean blockSchema=Boolean.TRUE.equals(jdbc.queryForObject("select to_regclass('public.chat_bloqueo') is not null",Boolean.class));
        UUID viewerId=viewer==null?null:UUID.fromString(viewer.id());
        String privacy=blockSchema?" and not exists(select 1 from chat_bloqueo b where (b.id_usuario=?::uuid and b.id_bloqueado=u.id_usuario) or (b.id_usuario=u.id_usuario and b.id_bloqueado=?::uuid)) ":"";
        String sql="""
          select u.id_usuario,trim(concat_ws(' ',nullif(u.nombre,''),nullif(u.apellido,''))) as nombre,p.foto,
                 case when exists(select 1 from sede s where s.id_dueno=u.id_usuario and s.estado='A') or lower(r.nombre) in ('dueno','dueño','owner') then 'Dueño' else 'Jugador' end as rol,pc.identificador
          from usuario u left join rol r on r.id_rol=u.id_rol
          left join perfil_jugador p on p.id_usuario=u.id_usuario
          left join perfil_comunidad pc on pc.id_usuario=u.id_usuario
          where u.estado='A' and (p.id_usuario is not null or pc.id_usuario is not null)
            and (translate(lower(trim(concat_ws(' ',nullif(u.nombre,''),nullif(u.apellido,'')))), 'áéíóúüñÁÉÍÓÚÜÑ', 'aeiouunaeiouun') like ? or pc.identificador like ?)
          """+privacy+" order by nombre,u.id_usuario limit 50";
        Object[] params=blockSchema?new Object[]{pattern,pattern,viewerId,viewerId}:new Object[]{pattern,pattern};
        return jdbc.query(sql,(rs,n)->new ProfileSearchResult(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5)),params);
    }

    @Transactional public void follow(AuthUserDto user,UUID target,boolean follow) {
        requireSchema(); UUID source=UUID.fromString(user.id()); requireUser(source); requireUser(target);
        String pair=source.toString().compareTo(target.toString())<0?source+":"+target:target+":"+source;
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?,0))",(r,n)->true,pair);
        if(new CommunitySafetyService(jdbc).blocked(source,target))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Este perfil no está disponible");
        if(source.equals(target)) throw invalid("No puedes seguirte a ti mismo");
        if(follow) {
            jdbc.update("insert into seguimiento_perfil(id_seguidor,id_seguido) values(?,?) on conflict do nothing",source,target);
            if(Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from information_schema.columns where table_schema='public' and table_name='chat_conversacion' and column_name='aceptada_en')",Boolean.class)))
                jdbc.update("update chat_conversacion set aceptada_en=coalesce(aceptada_en,now()) where iniciador=? and (usuario_a=? or usuario_b=?)",target,source,source);
        }
        else jdbc.update("delete from seguimiento_perfil where id_seguidor=? and id_seguido=?",source,target);
    }
    private static ResponseStatusException invalid(String message) { return new ResponseStatusException(HttpStatus.BAD_REQUEST,message); }
    private String inspectImage(String image) {
        validateImage(image);
        if (secureFiles == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "La revisión de imágenes no está disponible");
        try { return secureFiles.sanitizeInlineImage(image); }
        catch (pe.canchero.backend.service.files.FileDomainModels.FileRejectionException ex) {
            throw new ResponseStatusException(ex.status(), ex.getMessage());
        }
    }
    private static void validateImage(String image) {
        if(image==null || !image.startsWith("data:image/jpeg;base64,") || image.length()>150000) throw invalid("Cada foto debe ser JPEG y pesar menos de 110 KB después de optimizarse");

    }
}
