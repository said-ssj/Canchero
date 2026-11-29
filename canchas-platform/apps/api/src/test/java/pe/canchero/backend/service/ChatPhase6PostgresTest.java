package pe.canchero.backend.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.it.PostgresTestServer;
import pe.canchero.backend.it.PostgresTestSupport;
import pe.canchero.backend.service.files.AntivirusRouter;
import pe.canchero.backend.service.files.DocxSecurityScanner;
import pe.canchero.backend.service.files.FileAccessPolicy;
import pe.canchero.backend.service.files.FileDomainModels.FileMetadataDto;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitRequest;
import pe.canchero.backend.service.files.FileRateLimiter;
import pe.canchero.backend.service.files.FileUploadProperties;
import pe.canchero.backend.service.files.ImageSanitizer;
import pe.canchero.backend.service.files.InMemoryStorageObjectClient;
import pe.canchero.backend.service.files.MagicBytesDetector;
import pe.canchero.backend.service.files.PdfSecurityScanner;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.service.files.SensitiveEnvelopeCrypto;
import pe.canchero.backend.web.dto.AuthUserDto;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static pe.canchero.backend.it.PostgresTestSupport.*;

class ChatPhase6PostgresTest {

    @Configuration
    @EnableTransactionManagement
    static class Transactions {}

    private JdbcTemplate jdbc;
    private AnnotationConfigApplicationContext context;
    private SecureFileService fileService;
    private InMemoryStorageObjectClient storageClient;
    private ChatService chat;

    @BeforeEach
    void setup() throws Exception {
        PostgresTestServer.requireAvailable();
        PostgresTestServer.resetSchema();
        jdbc = PostgresTestSupport.jdbc();
        seedTwoVenues(jdbc);

        jdbc.execute("""
                DO $$ BEGIN
                  IF NOT EXISTS(select 1 from pg_roles where rolname='anon') THEN CREATE ROLE anon; END IF;
                  IF NOT EXISTS(select 1 from pg_roles where rolname='authenticated') THEN CREATE ROLE authenticated; END IF;
                END $$;
                ALTER TABLE public.usuario ADD COLUMN IF NOT EXISTS apellido text;
                CREATE TABLE IF NOT EXISTS public.perfil_jugador(id_usuario uuid primary key, foto text);
                DROP SCHEMA IF EXISTS realtime CASCADE; CREATE SCHEMA realtime;
                DROP SCHEMA IF EXISTS auth CASCADE; CREATE SCHEMA auth;
                CREATE FUNCTION auth.jwt() RETURNS jsonb LANGUAGE sql STABLE AS $$select coalesce(nullif(current_setting('request.jwt.claims',true),''),'{}')::jsonb$$;
                CREATE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE AS $$select (auth.jwt()->>'sub')::uuid$$;
                CREATE FUNCTION realtime.topic() RETURNS text LANGUAGE sql STABLE AS $$select current_setting('realtime.topic',true)$$;
                CREATE TABLE realtime.messages(extension text default 'broadcast',topic text,payload jsonb,private boolean);
                ALTER TABLE realtime.messages ENABLE ROW LEVEL SECURITY;
                GRANT USAGE ON SCHEMA realtime,auth TO authenticated;
                GRANT SELECT ON realtime.messages TO authenticated;
                CREATE FUNCTION realtime.send(payload jsonb,event text,topic text,private boolean DEFAULT true) RETURNS void
                  LANGUAGE sql AS $$insert into realtime.messages(topic,payload,private) values($3,$1,$4)$$;
                """);

        Path root = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("supabase/migrations"))) {
            root = root.getParent();
        }
        assertNotNull(root);
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261112000005_mensajeria_privada.sql")));
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261112060000_solicitudes_chat_privacidad.sql")));
        jdbc.execute("create table if not exists seguimiento_perfil(id_seguidor uuid,id_seguido uuid,primary key(id_seguidor,id_seguido)); create table if not exists perfil_comunidad(id_usuario uuid primary key,identificador varchar(30)); create table if not exists publicacion_perfil(id_publicacion uuid);");
        jdbc.update("insert into seguimiento_perfil values(?,?),(?,?)", PLAYER_1_ID, PLAYER_2_ID, PLAYER_2_ID, PLAYER_1_ID);

        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261125120000_servicio_archivos_seguro.sql")));
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261125200000_chat_adjuntos_eliminacion_estados.sql")));

        FileUploadProperties fileProps = FileUploadProperties.defaultsForTests();
        storageClient = new InMemoryStorageObjectClient();
        fileService = new SecureFileService(
                jdbc,
                fileProps,
                new FileRateLimiter(fileProps),
                new FileAccessPolicy(jdbc),
                new MagicBytesDetector(),
                new ImageSanitizer(),
                new PdfSecurityScanner(),
                new DocxSecurityScanner(),
                new AntivirusRouter(fileProps),
                new SensitiveEnvelopeCrypto(fileProps),
                storageClient,
                Clock.fixed(Instant.parse("2026-11-25T16:00:00Z"), ZoneOffset.UTC));

        context = new AnnotationConfigApplicationContext();
        context.register(Transactions.class);
        context.registerBean(JdbcTemplate.class, () -> jdbc);
        context.registerBean(DataSourceTransactionManager.class, () -> new DataSourceTransactionManager(jdbc.getDataSource()));
        context.registerBean(SecureFileService.class, () -> fileService);
        context.registerBean(ChatService.class, () -> new ChatService(jdbc, fileService));
        context.refresh();
        chat = context.getBean(ChatService.class);
    }

    @AfterEach
    void close() {
        if (context != null) context.close();
    }

    private FileMetadataDto uploadCleanImage(AuthUserDto user, UUID conversationId) throws Exception {
        BufferedImage img = new BufferedImage(12, 12, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.GREEN);
        g.fillRect(0, 0, 12, 12);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        byte[] bytes = baos.toByteArray();

        var init = fileService.initUpload(
                user,
                "127.0.0.1",
                "junit",
                new UploadInitRequest("CHAT_MESSAGE", conversationId.toString(), null, "cancha.png", "image/png", (long) bytes.length, 1, "CHUNKED_API"));
        fileService.uploadChunk(user, "127.0.0.1", init.fileId(), 0, bytes);
        return fileService.completeUpload(user, "127.0.0.1", "junit", init.fileId());
    }

    @Test
    void fullChatPhase6LifecycleAttachmentsStatusesDeleteAndReciprocalPrivacy() throws Exception {
        UUID convId = UUID.fromString(chat.open(PLAYER_1, PLAYER_2_ID).id());

        // 1. Subida segura (Fase 2) y envío solo con adjunto (sin texto obligatorio)
        FileMetadataDto img1 = uploadCleanImage(PLAYER_1, convId);
        ChatService.Message m1 = chat.send(PLAYER_1, convId, "", UUID.randomUUID(), List.of(img1.id()));
        assertEquals("enviado", m1.status());
        assertEquals(1, m1.attachments().size());
        assertTrue(m1.canDeleteForEveryone());
        assertEquals("Archivo adjunto", chat.list(PLAYER_1).getFirst().lastMessage());

        // Rechazar > 5 adjuntos en un mismo mensaje
        ResponseStatusException tooMany = assertThrows(ResponseStatusException.class, () -> chat.send(
                PLAYER_1,
                convId,
                "Muchos",
                UUID.randomUUID(),
                List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID())));
        assertEquals(HttpStatus.BAD_REQUEST, tooMany.getStatusCode());

        // 2. Entrega al consultar el destinatario -> estado pasa a "entregado" y permite borrar para todos antes de visto
        assertEquals(1, chat.messages(PLAYER_2, convId, null, null).items().size());
        ChatService.Message m1AfterDelivery = chat.messages(PLAYER_1, convId, null, null).items().getFirst();
        assertEquals("entregado", m1AfterDelivery.status());
        assertTrue(m1AfterDelivery.canDeleteForEveryone());

        // 3. Eliminar para todos antes de visto -> borra contenido real y archivo del storage, deja aviso "Mensaje eliminado"
        ChatService.Message deleted = chat.deleteForEveryone(PLAYER_1, convId, Long.parseLong(m1.id()), "127.0.0.1", "junit");
        assertTrue(deleted.deletedForEveryone());
        assertEquals("", deleted.text());
        assertTrue(deleted.attachments().isEmpty());
        assertEquals("Mensaje eliminado", chat.list(PLAYER_2).getFirst().lastMessage());
        assertEquals("eliminado", jdbc.queryForObject("select estado from public.archivo_seguro where id_archivo = ?", String.class, img1.id()));

        // 4. Segundo mensaje visto -> bloquea "Eliminar para todos" (409) y permite "Eliminar para mí"
        ChatService.Message m2 = chat.send(PLAYER_1, convId, "Nos vemos a las 8 pm", UUID.randomUUID());
        chat.read(PLAYER_2, convId, Long.parseLong(m2.id()));

        ChatService.Message m2Seen = chat.messages(PLAYER_1, convId, null, null).items().get(1);
        assertEquals("visto", m2Seen.status());
        assertNotNull(m2Seen.seenAt());
        assertFalse(m2Seen.canDeleteForEveryone());

        ResponseStatusException conflict = assertThrows(ResponseStatusException.class,
                () -> chat.deleteForEveryone(PLAYER_1, convId, Long.parseLong(m2.id()), "127.0.0.1", "junit"));
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());

        // Info del mensaje muestra horas reales mientras confirmaciones están activas
        ChatService.MessageInfo info = chat.messageInfo(PLAYER_1, convId, Long.parseLong(m2.id()));
        assertEquals("visto", info.status());
        assertNotNull(info.seenAt());
        assertTrue(info.readReceiptsVisible());

        // Eliminar para mí oculta solo para PLAYER_1, PLAYER_2 sigue viéndolo
        chat.deleteForMe(PLAYER_1, convId, Long.parseLong(m2.id()));
        assertEquals(1, chat.messages(PLAYER_1, convId, null, null).items().size());
        assertEquals(2, chat.messages(PLAYER_2, convId, null, null).items().size());

        // 5. Privacidad recíproca: si PLAYER_2 desactiva confirmaciones, ni PLAYER_1 ni PLAYER_2 ven "visto",
        // pero el servidor sigue bloqueando eliminar para todos si realmente se leyó.
        chat.updatePreferences(PLAYER_2, false);
        ChatService.Message m3 = chat.send(PLAYER_1, convId, "Mensaje privado lectura", UUID.randomUUID());
        chat.read(PLAYER_2, convId, Long.parseLong(m3.id()));

        ChatService.Message m3ViewedBySender = chat.messages(PLAYER_1, convId, null, null).items().stream()
                .filter(m -> m.id().equals(m3.id())).findFirst().orElseThrow();
        assertNotEquals("visto", m3ViewedBySender.status());
        assertNull(m3ViewedBySender.seenAt());

        ChatService.MessageInfo infoHidden = chat.messageInfo(PLAYER_1, convId, Long.parseLong(m3.id()));
        assertFalse(infoHidden.readReceiptsVisible());
        assertNull(infoHidden.seenAt());

        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> chat.deleteForEveryone(PLAYER_1, convId, Long.parseLong(m3.id()), "127.0.0.1", "junit")).getStatusCode());
    }
}
