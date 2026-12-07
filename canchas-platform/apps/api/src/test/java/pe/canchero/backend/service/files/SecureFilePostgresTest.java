package pe.canchero.backend.service.files;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.GpsDirectory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pe.canchero.backend.it.PostgresTestServer;
import pe.canchero.backend.service.files.FileDomainModels.FileRejectionException;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitRequest;
import pe.canchero.backend.web.dto.AuthUserDto;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static pe.canchero.backend.it.PostgresTestSupport.*;

class SecureFilePostgresTest {

    private static final UUID SUPER_ADMIN_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final AuthUserDto SUPER_ADMIN =
            new AuthUserDto(SUPER_ADMIN_ID.toString(), "Admin Sistema", "admin@canchero.pe", "999000111", "superadmin");

    private JdbcTemplate jdbc;
    private FileUploadProperties props;
    private InMemoryStorageObjectClient storage;
    private MutableClock clock;
    private SecureFileService service;

    @BeforeEach
    void setup() throws Exception {
        PostgresTestServer.requireAvailable();
        PostgresTestServer.resetSchema();
        jdbc = PostgresTestSupportJdbc();
        seedTwoVenues(jdbc);

        jdbc.execute("""
                DO $$ BEGIN
                  IF NOT EXISTS(select 1 from pg_roles where rolname='anon') THEN CREATE ROLE anon; END IF;
                  IF NOT EXISTS(select 1 from pg_roles where rolname='authenticated') THEN CREATE ROLE authenticated; END IF;
                END $$;
                ALTER TABLE public.usuario ADD COLUMN apellido text;
                CREATE TABLE public.perfil_jugador(id_usuario uuid primary key, foto text);
                DROP SCHEMA IF EXISTS realtime CASCADE; CREATE SCHEMA realtime;
                DROP SCHEMA IF EXISTS auth CASCADE; CREATE SCHEMA auth;
                CREATE FUNCTION auth.jwt() RETURNS jsonb LANGUAGE sql STABLE AS $$select '{}'::jsonb$$;
                CREATE FUNCTION auth.uid() RETURNS uuid LANGUAGE sql STABLE AS $$select null::uuid$$;
                CREATE FUNCTION realtime.topic() RETURNS text LANGUAGE sql STABLE AS $$select ''$$;
                CREATE TABLE realtime.messages(extension text default 'broadcast',topic text,payload jsonb,private boolean);
                CREATE FUNCTION realtime.send(payload jsonb,event text,topic text,private boolean DEFAULT true) RETURNS void LANGUAGE sql AS $$select$$;
                insert into rol (id_rol, nombre, descripcion, estado) values (4, 'superadmin', 'Super Administrador', 'A');
                insert into usuario (id_usuario, id_rol, nombre, correo, telefono, password_hash, estado)
                values ('99999999-9999-9999-9999-999999999999', 4, 'Admin Sistema', 'admin@canchero.pe', '999000111', 'hash', 'A');
                """);

        Path root = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("supabase/migrations"))) {
            root = root.getParent();
        }
        assertNotNull(root);
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261112000005_mensajeria_privada.sql")));
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261112060000_solicitudes_chat_privacidad.sql")));
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261125120000_servicio_archivos_seguro.sql")));
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261125200000_chat_adjuntos_eliminacion_estados.sql")));

        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261128054433_auditoria_imagenes_publicas.sql")));

        props = FileUploadProperties.defaultsForTests();
        storage = new InMemoryStorageObjectClient();
        clock = new MutableClock(Instant.parse("2026-11-25T15:00:00Z"));
        service = new SecureFileService(
                jdbc,
                props,
                new FileRateLimiter(50, 100, clock),
                new FileAccessPolicy(jdbc),
                new MagicBytesDetector(),
                new ImageSanitizer(),
                new PdfSecurityScanner(),
                new DocxSecurityScanner(),
                new AntivirusRouter(new LocalEicarDevScanner()),
                new SensitiveEnvelopeCrypto(props),
                storage,
                clock);
    }

    private static JdbcTemplate PostgresTestSupportJdbc() {
        return pe.canchero.backend.it.PostgresTestSupport.jdbc();
    }

    @Test
    void legacyInlinePhotoIsScannedAndReencoded() throws Exception {
        byte[] jpeg=createSampleImage("jpeg",40,40);
        var raw=new ByteArrayOutputStream(); raw.write(jpeg); raw.write("TRAILING_PRIVATE_METADATA".getBytes(StandardCharsets.US_ASCII));
        String source="data:image/jpeg;base64,"+java.util.Base64.getEncoder().encodeToString(raw.toByteArray());
        String clean=service.sanitizeInlineImage(source);
        byte[] pixels=java.util.Base64.getDecoder().decode(clean.substring(23));
        assertNotNull(ImageIO.read(new ByteArrayInputStream(pixels)));
        assertFalse(new String(pixels,StandardCharsets.ISO_8859_1).contains("TRAILING_PRIVATE_METADATA"));
        raw.write("X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*".getBytes(StandardCharsets.US_ASCII));
        String infected="data:image/jpeg;base64,"+java.util.Base64.getEncoder().encodeToString(raw.toByteArray());
        assertEquals("ANTIVIRUS_INFECTED",assertThrows(FileRejectionException.class,()->service.sanitizeInlineImage(infected)).rejectionCode());
    }

    @Test
    void publicImageIsScannedAndCannotExposePrivateFiles() throws Exception {
        byte[] png = createSampleImage("png", 40, 40);
        var init = service.initUpload(PLAYER_1, "127.0.0.1", "JUnit",
            new UploadInitRequest("PUBLIC_IMAGE", null, "venue", "photo.png", "image/png", (long)png.length, 1, "CHUNKED_API"));
        service.uploadChunk(PLAYER_1, "127.0.0.1", init.fileId(), 0, png);
        assertThrows(FileRejectionException.class, () -> service.servePublicImage(init.fileId()));
        service.completeUpload(PLAYER_1, "127.0.0.1", "JUnit", init.fileId());
        var served = service.servePublicImage(init.fileId());
        assertEquals("image/png", served.mimeType());
        assertNotNull(ImageIO.read(new ByteArrayInputStream(served.bytes())));
        jdbc.update("update archivo_seguro set contexto='OWNER_VERIFICATION', sensible=true where id_archivo=?", init.fileId());
        assertThrows(FileRejectionException.class, () -> service.servePublicImage(init.fileId()));
        assertThrows(FileRejectionException.class, () -> service.initUpload(PLAYER_1, "127.0.0.1", "JUnit",
            new UploadInitRequest("PUBLIC_IMAGE", null, null, "doc.pdf", "application/pdf", 100L, 1, "CHUNKED_API")));
    }

    @Test
    void sentChatAttachmentsDoNotConsumeNextMessageOrAnotherAuthorsLimit() throws Exception {
        UUID conv=UUID.randomUUID();
        jdbc.update("insert into chat_conversacion(id_conversacion,usuario_a,usuario_b) values(?,?,?)",conv,PLAYER_1_ID,PLAYER_2_ID);
        jdbc.update("insert into chat_miembro(id_conversacion,id_usuario) values(?,?),(?,?)",conv,PLAYER_1_ID,conv,PLAYER_2_ID);
        byte[] png=createSampleImage("png",40,40);
        for(int i=0;i<6;i++) {
            var upload=service.initUpload(PLAYER_1,"127.0.0.1","JUnit",new UploadInitRequest("CHAT_MESSAGE",conv.toString(),null,"image.png","image/png",(long)png.length,1,"CHUNKED_API"));
            service.uploadChunk(PLAYER_1,"127.0.0.1",upload.fileId(),0,png);
            service.completeUpload(PLAYER_1,"127.0.0.1","JUnit",upload.fileId());
            Long message=jdbc.queryForObject("insert into chat_mensaje(id_conversacion,id_autor,id_solicitud,contenido) values(?,?,?,?) returning id_mensaje",Long.class,conv,PLAYER_1_ID,UUID.randomUUID(),"Adjunto");
            jdbc.update("insert into chat_mensaje_adjunto(id_mensaje,id_archivo,orden) values(?,?,0)",message,upload.fileId());
        }
        for(int i=0;i<5;i++) service.initUpload(PLAYER_2,"127.0.0.2","JUnit",new UploadInitRequest("CHAT_MESSAGE",conv.toString(),null,"image.png","image/png",(long)png.length,1,"CHUNKED_API"));
        assertNotNull(service.initUpload(PLAYER_1,"127.0.0.1","JUnit",new UploadInitRequest("CHAT_MESSAGE",conv.toString(),null,"next.png","image/png",(long)png.length,1,"CHUNKED_API")).fileId());
    }

    @Test
    void enforcesMaxFilesPerEntityAndAbortCleanup() throws Exception {
        UUID convId = UUID.randomUUID();
        jdbc.update("insert into chat_conversacion (id_conversacion, usuario_a, usuario_b) values (?, ?, ?)", convId, PLAYER_1_ID, PLAYER_2_ID);
        jdbc.update("insert into chat_miembro (id_conversacion, id_usuario) values (?, ?), (?, ?)", convId, PLAYER_1_ID, convId, PLAYER_2_ID);

        byte[] cleanPng = createSampleImage("png", 40, 40);
        for (int i = 0; i < 5; i++) {
            var init = service.initUpload(PLAYER_1, "190.12.1.10", "JUnit",
                    new UploadInitRequest("CHAT_MESSAGE", convId.toString(), null, "foto-" + i + ".png", "image/png", (long) cleanPng.length, 1, "CHUNKED_API"));
            service.uploadChunk(PLAYER_1, "190.12.1.10", init.fileId(), 0, cleanPng);
            if (i == 0) {
                service.abortUpload(PLAYER_1, "190.12.1.10", "JUnit", init.fileId());
            } else {
                service.completeUpload(PLAYER_1, "190.12.1.10", "JUnit", init.fileId());
            }
        }
        // Solo 4 activos porque el primero fue cancelado (abort), así que entra 1 más
        var fifth = service.initUpload(PLAYER_1, "190.12.1.10", "JUnit",
                new UploadInitRequest("CHAT_MESSAGE", convId.toString(), null, "foto-5.png", "image/png", (long) cleanPng.length, 1, "CHUNKED_API"));
        assertNotNull(fifth.fileId());

        // El 6to archivo en el mismo mensaje/conversación supera maxPerChatMessage=5
        var maxEx = assertThrows(FileRejectionException.class, () ->
                service.initUpload(PLAYER_1, "190.12.1.10", "JUnit",
                        new UploadInitRequest("CHAT_MESSAGE", convId.toString(), null, "foto-6.png", "image/png", (long) cleanPng.length, 1, "CHUNKED_API")));
        assertEquals("MAX_FILES_PER_ENTITY_EXCEEDED", maxEx.rejectionCode());
    }

    @Test
    void completeLifecycleChatAndSensitiveOwnerVerificationWithAuditAndRetentionPurge() throws Exception {
        // 1. Nombre con path traversal se rechaza y queda en archivo_intento_rechazado
        UUID convId = UUID.randomUUID();
        jdbc.update("insert into chat_conversacion (id_conversacion, usuario_a, usuario_b) values (?, ?, ?)", convId, PLAYER_1_ID, PLAYER_2_ID);
        jdbc.update("insert into chat_miembro (id_conversacion, id_usuario) values (?, ?), (?, ?)", convId, PLAYER_1_ID, convId, PLAYER_2_ID);

        var traversalEx = assertThrows(FileRejectionException.class, () ->
                service.initUpload(PLAYER_1, "190.12.1.10", "JUnit",
                        new UploadInitRequest("CHAT_MESSAGE", convId.toString(), null, "../../evil.png", "image/png", 1024L, 1, "CHUNKED_API")));
        assertEquals("PATH_TRAVERSAL_ATTEMPT", traversalEx.rejectionCode());
        assertEquals(1, service.listRejectedAttempts(SUPER_ADMIN).size());

        // 2. Subida válida de imagen por chunks en CHAT_MESSAGE (renombrado UUID, miembros acceden, tercero bloqueado)
        byte[] cleanPng = createSampleImage("png", 100, 80);
        int mid = cleanPng.length / 2;
        var chatInit = service.initUpload(PLAYER_1, "190.12.1.10", "JUnit",
                new UploadInitRequest("CHAT_MESSAGE", convId.toString(), null, "cancha-norte-original.png", "image/png", (long) cleanPng.length, 2, "CHUNKED_API"));
        assertEquals("pendiente", chatInit.estado());
        service.uploadChunk(PLAYER_1, "190.12.1.10", chatInit.fileId(), 0, java.util.Arrays.copyOfRange(cleanPng, 0, mid));
        service.uploadChunk(PLAYER_1, "190.12.1.10", chatInit.fileId(), 1, java.util.Arrays.copyOfRange(cleanPng, mid, cleanPng.length));

        var chatMeta = service.completeUpload(PLAYER_1, "190.12.1.10", "JUnit", chatInit.fileId());
        assertEquals("limpio", chatMeta.estado());
        assertEquals("png", chatMeta.extension());
        assertNull(chatMeta.gpsLatitude()); // En chats jamás se guarda GPS

        // Miembro 2 obtiene URL firmada y descarga correctamente
        var signedForPeer = service.issueSignedUrl(PLAYER_2, "190.12.1.20", "JUnit", chatInit.fileId(), true);
        assertEquals("inline", signedForPeer.disposition());
        String token = signedForPeer.url().substring(signedForPeer.url().indexOf("token=") + 6);
        long exp = Long.parseLong(signedForPeer.url().replaceAll(".*exp=([0-9]+).*", "$1"));
        var downloaded = service.serveSignedContent(chatInit.fileId(), PLAYER_2_ID, exp, "inline", token, "190.12.1.20", "JUnit");
        assertTrue(downloaded.bytes().length > 0);
        assertEquals("image/png", downloaded.mimeType());
        assertEquals(chatInit.fileId() + ".png", downloaded.downloadFilename());

        // Tercero ajeno al chat (OWNER_A) recibe 403
        assertThrows(FileRejectionException.class, () ->
                service.issueSignedUrl(OWNER_A, "190.12.1.30", "JUnit", chatInit.fileId(), true));

        // 3. Archivo sensible (OWNER_VERIFICATION): bucket separado + cifrado AES + extracción GPS + limpieza EXIF + acceso solo admin + auditoría
        byte[] photoWithGps = jpegWithLimaGps(createSampleImage("jpg", 90, 90));
        var kycInit = service.initUpload(OWNER_A, "200.1.2.3", "JUnit",
                new UploadInitRequest("OWNER_VERIFICATION", OWNER_A_ID.toString(), "fachada_con_codigo", "foto_fachada.jpg", "image/jpeg", (long) photoWithGps.length, 1, "CHUNKED_API"));
        assertEquals(props.sensitiveBucket(), kycInit.bucket());
        service.uploadChunk(OWNER_A, "200.1.2.3", kycInit.fileId(), 0, photoWithGps);
        var kycMeta = service.completeUpload(OWNER_A, "200.1.2.3", "JUnit", kycInit.fileId());
        assertTrue(kycMeta.sensitive());
        assertNotNull(kycMeta.gpsLatitude());
        assertEquals(-12.0464, kycMeta.gpsLatitude(), 0.005);

        // El propio dueño u otro jugador NO pueden ver documentos sensibles aprobados (solo rol admin), y el intento queda auditado (ACCESS_DENIED)
        var deniedEx = assertThrows(FileRejectionException.class, () ->
                service.issueSignedUrl(OWNER_A, "200.1.2.3", "JUnit", kycInit.fileId(), true));
        assertEquals("SENSITIVE_ADMIN_ONLY", deniedEx.rejectionCode());

        // El superadmin sí accede y descarga el binario ya descifrado y sin EXIF GPS
        var adminSigned = service.issueSignedUrl(SUPER_ADMIN, "200.1.2.9", "AdminUI", kycInit.fileId(), true);
        String adminToken = adminSigned.url().substring(adminSigned.url().indexOf("token=") + 6);
        long adminExp = Long.parseLong(adminSigned.url().replaceAll(".*exp=([0-9]+).*", "$1"));
        var adminContent = service.serveSignedContent(kycInit.fileId(), SUPER_ADMIN_ID, adminExp, "inline", adminToken, "200.1.2.9", "AdminUI");
        var strippedExif = ImageMetadataReader.readMetadata(new ByteArrayInputStream(adminContent.bytes()));
        assertNull(strippedExif.getFirstDirectoryOfType(GpsDirectory.class));

        var audits = service.listAuditLogs(SUPER_ADMIN, kycInit.fileId());
        assertTrue(audits.stream().anyMatch(a -> "UPLOAD_COMPLETE".equals(a.action())));
        assertTrue(audits.stream().anyMatch(a -> "ACCESS_DENIED".equals(a.action())));
        assertTrue(audits.stream().anyMatch(a -> "VIEW_URL".equals(a.action())));
        assertTrue(audits.stream().anyMatch(a -> "DOWNLOAD_CONTENT".equals(a.action())));

        // 4. Purga por retención Ley 29733 al avanzar el reloj 181 días
        clock.advance(Duration.ofDays(181));
        int purged = service.purgeExpiredFiles();
        assertEquals(1, purged);
        assertEquals("eliminado", jdbc.queryForObject("select estado from public.archivo_seguro where id_archivo = ?", String.class, kycInit.fileId()));
        assertTrue(service.listAuditLogs(SUPER_ADMIN, kycInit.fileId()).stream().anyMatch(a -> "RETENTION_PURGE".equals(a.action())));
    }

    @Test
    void rejectsExeDisguisedAsJpgAndUpdatesStateToRechazado() {
        UUID convId = UUID.randomUUID();
        jdbc.update("insert into chat_conversacion (id_conversacion, usuario_a, usuario_b) values (?, ?, ?)", convId, PLAYER_1_ID, PLAYER_2_ID);
        jdbc.update("insert into chat_miembro (id_conversacion, id_usuario) values (?, ?), (?, ?)", convId, PLAYER_1_ID, convId, PLAYER_2_ID);

        byte[] disguisedExe = "MZ\u0090\u0000not-a-jpg".getBytes(StandardCharsets.ISO_8859_1);
        var init = service.initUpload(PLAYER_1, "190.12.1.10", "JUnit",
                new UploadInitRequest("CHAT_MESSAGE", convId.toString(), null, "trampa.jpg", "image/jpeg", (long) disguisedExe.length, 1, "CHUNKED_API"));
        service.uploadChunk(PLAYER_1, "190.12.1.10", init.fileId(), 0, disguisedExe);

        var ex = assertThrows(FileRejectionException.class, () ->
                service.completeUpload(PLAYER_1, "190.12.1.10", "JUnit", init.fileId()));
        assertEquals("BLOCKED_EXECUTABLE_OR_SCRIPT", ex.rejectionCode());
        assertEquals("rechazado", jdbc.queryForObject("select estado from public.archivo_seguro where id_archivo = ?", String.class, init.fileId()));
    }

    @Test
    void rejectsImageWithAppendedEicarBeforeStrippingAndRecordsRejection() throws Exception {
        UUID convId = UUID.randomUUID();
        jdbc.update("insert into chat_conversacion (id_conversacion, usuario_a, usuario_b) values (?, ?, ?)", convId, PLAYER_1_ID, PLAYER_2_ID);
        jdbc.update("insert into chat_miembro (id_conversacion, id_usuario) values (?, ?), (?, ?)", convId, PLAYER_1_ID, convId, PLAYER_2_ID);

        byte[] cleanJpg = createSampleImage("jpg", 40, 40);
        byte[] eicar = "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*".getBytes(StandardCharsets.US_ASCII);
        byte[] infectedJpg = new byte[cleanJpg.length + eicar.length];
        System.arraycopy(cleanJpg, 0, infectedJpg, 0, cleanJpg.length);
        System.arraycopy(eicar, 0, infectedJpg, cleanJpg.length, eicar.length);

        var init = service.initUpload(PLAYER_1, "190.12.1.11", "JUnit",
                new UploadInitRequest("CHAT_MESSAGE", convId.toString(), null, "infectada.jpg", "image/jpeg", (long) infectedJpg.length, 1, "CHUNKED_API"));
        service.uploadChunk(PLAYER_1, "190.12.1.11", init.fileId(), 0, infectedJpg);

        var ex = assertThrows(FileRejectionException.class, () ->
                service.completeUpload(PLAYER_1, "190.12.1.11", "JUnit", init.fileId()));
        assertEquals("ANTIVIRUS_INFECTED", ex.rejectionCode());
        assertEquals("rechazado", jdbc.queryForObject("select estado from public.archivo_seguro where id_archivo = ?", String.class, init.fileId()));
        assertEquals("infectado", jdbc.queryForObject("select escaneo_av_estado from public.archivo_seguro where id_archivo = ?", String.class, init.fileId()));
        assertTrue(service.listRejectedAttempts(SUPER_ADMIN).stream().anyMatch(r -> "ANTIVIRUS_INFECTED".equals(r.rejectionCode())));
    }

    private static byte[] createSampleImage(String format, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(249, 115, 22));
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, format, baos);
        return baos.toByteArray();
    }

    private static byte[] jpegWithLimaGps(byte[] jpg) throws Exception {
        ByteBuffer tiff = ByteBuffer.allocate(128).order(ByteOrder.BIG_ENDIAN);
        tiff.put((byte) 'M').put((byte) 'M').putShort((short) 0x002A).putInt(8);
        tiff.putShort((short) 1);
        tiff.putShort((short) 0x8825).putShort((short) 4).putInt(1).putInt(26);
        tiff.putInt(0);
        tiff.putShort((short) 4);
        tiff.putShort((short) 0x0001).putShort((short) 2).putInt(2).put((byte) 'S').put((byte) 0).putShort((short) 0);
        tiff.putShort((short) 0x0002).putShort((short) 5).putInt(3).putInt(80);
        tiff.putShort((short) 0x0003).putShort((short) 2).putInt(2).put((byte) 'W').put((byte) 0).putShort((short) 0);
        tiff.putShort((short) 0x0004).putShort((short) 5).putInt(3).putInt(104);
        tiff.putInt(0);
        writeDms(tiff, 80, 12.0464);
        writeDms(tiff, 104, 77.0428);
        byte[] tiffBytes = tiff.array();
        int app1Len = 2 + 6 + tiffBytes.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF);
        out.write(0xD8);
        out.write(0xFF);
        out.write(0xE1);
        out.write((app1Len >> 8) & 0xFF);
        out.write(app1Len & 0xFF);
        out.write("Exif\0\0".getBytes(StandardCharsets.US_ASCII));
        out.write(tiffBytes);
        out.write(jpg, 2, jpg.length - 2);
        return out.toByteArray();
    }

    private static void writeDms(ByteBuffer buf, int offset, double absDeg) {
        int deg = (int) absDeg;
        double minFull = (absDeg - deg) * 60.0;
        int min = (int) minFull;
        long secScaled = Math.round((minFull - min) * 60.0 * 1000.0);
        buf.position(offset);
        buf.putInt(deg).putInt(1);
        buf.putInt(min).putInt(1);
        buf.putInt((int) secScaled).putInt(1000);
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant initial) {
            this.instant = initial;
        }

        void advance(Duration delta) {
            this.instant = this.instant.plus(delta);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
