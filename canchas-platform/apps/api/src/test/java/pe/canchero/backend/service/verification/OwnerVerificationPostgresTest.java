package pe.canchero.backend.service.verification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.it.PostgresTestServer;
import pe.canchero.backend.service.MailService;
import pe.canchero.backend.service.VenueService;
import pe.canchero.backend.service.files.AntivirusRouter;
import pe.canchero.backend.service.files.DocxSecurityScanner;
import pe.canchero.backend.service.files.FileAccessPolicy;
import pe.canchero.backend.service.files.FileRateLimiter;
import pe.canchero.backend.service.files.FileUploadProperties;
import pe.canchero.backend.service.files.ImageSanitizer;
import pe.canchero.backend.service.files.InMemoryStorageObjectClient;
import pe.canchero.backend.service.files.LocalEicarDevScanner;
import pe.canchero.backend.service.files.MagicBytesDetector;
import pe.canchero.backend.service.files.PdfSecurityScanner;
import pe.canchero.backend.service.files.SecureFileService;
import pe.canchero.backend.service.files.SensitiveEnvelopeCrypto;
import pe.canchero.backend.service.files.FileDomainModels.UploadInitRequest;
import pe.canchero.backend.service.verification.VerificationModels.AdminReviewUpdateRequest;
import pe.canchero.backend.service.verification.VerificationModels.BookingProblemReportRequest;
import pe.canchero.backend.service.verification.VerificationModels.ResolveProblemRequest;
import pe.canchero.backend.service.verification.VerificationModels.SaveDraftRequest;
import pe.canchero.backend.web.dto.AuthUserDto;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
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

class OwnerVerificationPostgresTest {

    private static final UUID SUPER_ADMIN_ID = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private static final AuthUserDto SUPER_ADMIN =
            new AuthUserDto(SUPER_ADMIN_ID.toString(), "Admin Plataforma", "admin@canchero.pe", "999000111", "superadmin");

    private JdbcTemplate jdbc;
    private MutableClock clock;
    private SecureFileService fileService;
    private OwnerVerificationService verificationService;
    private PayoutProtectionService payoutService;

    @BeforeEach
    void setup() throws Exception {
        PostgresTestServer.requireAvailable();
        PostgresTestServer.resetSchema();
        jdbc = pe.canchero.backend.it.PostgresTestSupport.jdbc();
        seedTwoVenues(jdbc);

        jdbc.execute("""
                DO $$ BEGIN
                  IF NOT EXISTS(select 1 from pg_roles where rolname='anon') THEN CREATE ROLE anon; END IF;
                  IF NOT EXISTS(select 1 from pg_roles where rolname='authenticated') THEN CREATE ROLE authenticated; END IF;
                END $$;
                insert into rol (id_rol, nombre, descripcion, estado) values (4, 'superadmin', 'Super Administrador', 'A');
                insert into usuario (id_usuario, id_rol, nombre, correo, telefono, password_hash, estado)
                values ('99999999-9999-9999-9999-999999999999', 4, 'Admin Plataforma', 'admin@canchero.pe', '999000111', 'hash', 'A');
                """);

        Path root = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("supabase/migrations"))) {
            root = root.getParent();
        }
        assertNotNull(root);
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261125120000_servicio_archivos_seguro.sql")));
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261125160000_verificacion_duenos_antifraude.sql")));

        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261128053501_auditoria_estados_financieros.sql")));

        clock = new MutableClock(Instant.parse("2026-11-25T15:00:00Z"));
        FileUploadProperties fileProps = FileUploadProperties.defaultsForTests();
        fileService = new SecureFileService(
                jdbc,
                fileProps,
                new FileRateLimiter(100, 200, clock),
                new FileAccessPolicy(jdbc),
                new MagicBytesDetector(),
                new ImageSanitizer(),
                new PdfSecurityScanner(),
                new DocxSecurityScanner(),
                new AntivirusRouter(new LocalEicarDevScanner()),
                new SensitiveEnvelopeCrypto(fileProps),
                new InMemoryStorageObjectClient(),
                clock);

        var identityClient = new HttpIdentityRegistryClient("none", "", new com.fasterxml.jackson.databind.ObjectMapper());
        var mailService = new MailService("", "noreply@canchero.pe", "http://localhost:4200");
        verificationService = new OwnerVerificationService(
                jdbc, identityClient, fileService, mailService, 250, 365, 7, 5, true, clock);
        payoutService = new PayoutProtectionService(jdbc, 24, 7, clock);
    }

    @Test
    void maturityMakesBalanceAvailableWithoutClaimingAMoneyTransfer() {
        jdbc.update("update sede set estado_verificacion='VERIFICADA' where id_sede=?", VENUE_A);
        jdbc.update("insert into reserva(id_reserva,id_cliente,id_cancha,id_estado_reserva,id_usuario,fecha_reserva,hora_inicio,hora_fin,monto_total,adelanto,saldo,estado) values(5002,?,101,2,?,'2026-11-25','18:00','19:00',120,120,0,'A')",CLIENT_2_ID,PLAYER_2_ID);
        payoutService.registerHeldPayoutIfReady(5002,BigDecimal.valueOf(120),BigDecimal.valueOf(120));
        clock.advance(Duration.ofDays(10));
        assertEquals(1,payoutService.releaseMaturedPayouts());
        assertEquals("DISPONIBLE",jdbc.queryForObject("select estado from retencion_pago_dueno where id_reserva=5002",String.class));
        assertNull(jdbc.queryForObject("select liberado_en from retencion_pago_dueno where id_reserva=5002",java.sql.Timestamp.class));
        assertEquals(0,payoutService.releaseMaturedPayouts());
        payoutService.reportProblem(PLAYER_2,5002,new BookingProblemReportRequest("OTRO","Incidencia de prueba para revisión"));
        assertEquals("EN_DISPUTA",jdbc.queryForObject("select estado from retencion_pago_dueno where id_reserva=5002",String.class));
    }

    @Test
    void failedOtpCommitsCounterAndLocksOutSixthAttemptThroughSpringProxy() throws Exception {
        var draft = verificationService.getOrCreateActiveDraft(PLAYER_1, "127.0.0.1");
        var sent = verificationService.sendContactOtp(PLAYER_1, draft.id(), "PHONE", "987654321");
        String wrong = "000000".equals(sent.devPreviewCode()) ? "111111" : "000000";
        var interceptor = new org.springframework.transaction.interceptor.TransactionInterceptor();
        interceptor.setTransactionManager(new org.springframework.jdbc.datasource.DataSourceTransactionManager(jdbc.getDataSource()));
        interceptor.setTransactionAttributeSource(new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource());
        var factory = new org.springframework.aop.framework.ProxyFactory(verificationService);
        factory.setProxyTargetClass(true);factory.addAdvice(interceptor);
        var proxy = (OwnerVerificationService) factory.getProxy();
        for (int i=0;i<5;i++) assertEquals(422,assertThrows(ResponseStatusException.class,
            () -> proxy.verifyContactOtp(PLAYER_1,draft.id(),"PHONE",wrong)).getStatusCode().value());
        assertEquals(5,jdbc.queryForObject("select intentos from public.verificacion_codigo_contacto where id_solicitud=?",Integer.class,draft.id()));
        assertEquals(429,assertThrows(ResponseStatusException.class,
            () -> proxy.verifyContactOtp(PLAYER_1,draft.id(),"PHONE",wrong)).getStatusCode().value());
    }

    @Test
    void fullFiveLayerVerificationAndAddressDisputeAndPayoutProtection() throws Exception {
        // 1. Jugador 1 inicia borrador (recibe código único CAN-XXXX)
        var draft = verificationService.getOrCreateActiveDraft(PLAYER_1, "190.1.1.1");
        assertEquals("BORRADOR", draft.status());
        assertTrue(draft.codigoFotoUnico().startsWith("CAN-"));

        // 2. Capa 2 bloquea recibo de luz/agua como prueba insuficiente
        var utilityEx = assertThrows(ResponseStatusException.class, () ->
                verificationService.saveDraft(PLAYER_1, "190.1.1.1", draft.id(),
                        new SaveDraftRequest(1, "PERSONA_NATURAL", "44556677", "Jugador Uno", null, null, null,
                                null, null, null, null, null, "RECIBO_LUZ", null,
                                null, null, null, null, null, null, null, null, null,
                                null, null, null, null, null, null, false)));
        assertEquals(400, utilityEx.getStatusCode().value());

        // 3. Subida de archivos seguros (Fase 2) incluyendo foto con GPS Lima dentro de tolerancia 250 m
        UUID dniFrente = uploadVerificationImage(PLAYER_1, "dni_frente.png", false);
        UUID dniReverso = uploadVerificationImage(PLAYER_1, "dni_reverso.png", false);
        UUID selfieDni = uploadVerificationImage(PLAYER_1, "selfie.png", false);
        UUID docLocal = uploadVerificationImage(PLAYER_1, "licencia.png", false);
        UUID fotoCodigo = uploadVerificationImage(PLAYER_1, "cancha_codigo.png", false);
        UUID fotoGps = uploadVerificationImage(PLAYER_1, "cancha_gps.jpg", true);

        // OTP de celular y correo
        var phoneOtp = verificationService.sendContactOtp(PLAYER_1, draft.id(), "PHONE", "987654321");
        assertNotNull(phoneOtp.devPreviewCode());
        verificationService.verifyContactOtp(PLAYER_1, draft.id(), "PHONE", phoneOtp.devPreviewCode());

        // Capa 4 con titular DISTINTO -> bloquea envío
        verificationService.saveDraft(PLAYER_1, "190.1.1.1", draft.id(),
                new SaveDraftRequest(4, "PERSONA_NATURAL", "44556677", "Jugador Uno Perez", null, null, null,
                        "987654321", "jugador1@canchero.pe", dniFrente, dniReverso, selfieDni,
                        "LICENCIA_MUNICIPAL", docLocal,
                        "Complejo Deportivo Miraflores", "Av. Larco 123", "Lima", -12.0464, -77.0428,
                        "https://maps.google.com/?q=-12.0464,-77.0428",
                        fotoCodigo, fotoGps, clock.instant().plus(Duration.ofDays(1)),
                        "CUENTA_BANCARIA", "BCP", "193-11122233-0-99", null,
                        "Tercero Ajeno", "99887766", true));

        var mismatchEx = assertThrows(ResponseStatusException.class, () ->
                verificationService.submitForReview(PLAYER_1, "190.1.1.1", draft.id()));
        assertEquals(422, mismatchEx.getStatusCode().value());

        // Corregir Capa 4 a titular coincidente -> guardar y enviar a revisión
        var ready = verificationService.saveDraft(PLAYER_1, "190.1.1.1", draft.id(),
                new SaveDraftRequest(4, null, null, null, null, null, null,
                        null, null, null, null, null, null, null,
                        null, null, null, null, null, null,
                        null, null, null,
                        "YAPE", "Yape", null, "987654321",
                        "Jugador Uno Perez", "44556677", true));
        assertTrue(ready.titularCoincide());
        assertEquals(Boolean.TRUE, ready.gpsDentroTolerancia());

        var submitted = verificationService.submitForReview(PLAYER_1, "190.1.1.1", draft.id());
        assertEquals("EN_REVISION", submitted.status());

        // 4. Visor seguro de documentos solo permite superadmin
        assertThrows(ResponseStatusException.class, () ->
                verificationService.issueAdminDocumentViewerUrl(PLAYER_1, "190.1.1.1", "Browser", draft.id(), dniFrente));
        var adminViewer = verificationService.issueAdminDocumentViewerUrl(
                SUPER_ADMIN, "10.0.0.1", "AdminUI", draft.id(), dniFrente);
        assertTrue(adminViewer.url().contains("/api/files/" + dniFrente + "/content"));

        // 5. Panel Admin: no aprueba sin los 5 checks y videollamada COMPLETADA
        var missingChecklistEx = assertThrows(ResponseStatusException.class, () ->
                verificationService.approveApplication(SUPER_ADMIN, "10.0.0.1", draft.id(), "OK", false));
        assertEquals(422, missingChecklistEx.getStatusCode().value());

        verificationService.updateAdminReview(SUPER_ADMIN, "10.0.0.1", draft.id(),
                new AdminReviewUpdateRequest(true, true, true, true, true,
                        clock.instant(), "https://meet.google.com/abc-defg-hij", "COMPLETADA",
                        "APROBADA", "Cancha inspeccionada ok", true));

        var approved = verificationService.approveApplication(
                SUPER_ADMIN, "10.0.0.1", draft.id(), "Todo conforme", false);
        assertEquals("VERIFICADA", approved.status());
        assertNotNull(approved.venueId());

        // La nueva sede aparece en el catálogo público con verificada = true
        var venueService = new VenueService(jdbc);
        var publicVenues = venueService.listVenues(null, null, null);
        assertTrue(publicVenues.stream().anyMatch(v -> v.id().equals(String.valueOf(approved.venueId())) && v.verificada()));

        // 6. Capa 5: Retención de pagos (7 días para sede nueva) + Reportar problema congela pago
        jdbc.update("insert into tipo_cancha (id_tipo_cancha, nombre) values (1, 'Futbol 7') on conflict (id_tipo_cancha) do nothing");
        jdbc.update("insert into cancha (id_cancha, id_sede, id_tipo_cancha, nombre_numero, estado) values (900, ?, 1, 'Cancha Verificada', 'A')",
                approved.venueId());
        jdbc.update("""
                insert into reserva (id_reserva, id_cliente, id_cancha, id_estado_reserva, id_usuario,
                                     fecha_reserva, hora_inicio, hora_fin, monto_total, adelanto, saldo, estado)
                values (5001, ?, 900, 2, ?, '2026-11-25', '18:00:00', '19:00:00', 120.00, 120.00, 0, 'A')
                """, CLIENT_2_ID, PLAYER_2_ID);

        payoutService.registerHeldPayoutIfReady(5001, BigDecimal.valueOf(120), BigDecimal.valueOf(120));
        var payouts = payoutService.listAdminPayouts(SUPER_ADMIN);
        var held = payouts.stream().filter(p -> p.bookingId() == 5001).findFirst().orElseThrow();
        assertTrue(held.newVenueRule());
        assertEquals("RETENIDO", held.status());

        // Jugador 2 reporta que la cancha no existe -> congela pago a EN_DISPUTA
        var report = payoutService.reportProblem(PLAYER_2, 5001,
                new BookingProblemReportRequest("CANCHA_NO_EXISTE", "Llegamos al local y estaba cerrado sin cancha."));
        assertEquals("ABIERTO", report.status());
        assertEquals("EN_DISPUTA", jdbc.queryForObject("select estado from public.retencion_pago_dueno where id_reserva = 5001", String.class));

        // Ni pasando 10 días se libera un pago en disputa
        clock.advance(Duration.ofDays(10));
        assertEquals(0, payoutService.releaseMaturedPayouts());

        // Admin aprueba una solicitud; no equivale a devolver fondos
        var resolved = payoutService.resolveProblemReport(SUPER_ADMIN, report.id(),
                new ResolveProblemRequest(true, "Confirmado incumplimiento del local; solicitar devolución."));
        assertEquals("REEMBOLSO_PENDIENTE", resolved.status());
        assertEquals("EN_DISPUTA", jdbc.queryForObject("select estado from public.retencion_pago_dueno where id_reserva = 5001", String.class));

        // 7. Regla "Una dirección, un dueño": segundo usuario reclama "Av Larco 123" -> ambas quedan SUSPENDIDA
        var rivalDraft = verificationService.getOrCreateActiveDraft(PLAYER_2, "190.2.2.2");
        UUID rDoc1 = uploadVerificationImage(PLAYER_2, "dni_f.png", false);
        UUID rDoc2 = uploadVerificationImage(PLAYER_2, "dni_r.png", false);
        UUID rDoc3 = uploadVerificationImage(PLAYER_2, "self.png", false);
        UUID rDoc4 = uploadVerificationImage(PLAYER_2, "contrato.png", false);
        UUID rDoc5 = uploadVerificationImage(PLAYER_2, "codigo.png", false);
        verificationService.saveDraft(PLAYER_2, "190.2.2.2", rivalDraft.id(),
                new SaveDraftRequest(4, "PERSONA_NATURAL", "88776655", "Jugador Dos", null, null, null,
                        "911222333", "jugador2@canchero.pe", rDoc1, rDoc2, rDoc3,
                        "CONTRATO_ALQUILER", rDoc4,
                        "Otro Complejo", "Av Larco 123", "Lima", null, null, null,
                        rDoc5, null, null,
                        "YAPE", "Yape", null, "911222333",
                        "Jugador Dos", "88776655", true));
        var disputed = verificationService.submitForReview(PLAYER_2, "190.2.2.2", rivalDraft.id());
        assertEquals("SUSPENDIDA", disputed.status());
        assertTrue(disputed.enDisputaDireccion());

        // La solicitud original y la sede también pasaron a SUSPENDIDA y salieron del catálogo público
        assertEquals("SUSPENDIDA", verificationService.getAdminDetail(SUPER_ADMIN, draft.id()).application().status());
        assertFalse(venueService.listVenues(null, null, null).stream()
                .anyMatch(v -> v.id().equals(String.valueOf(approved.venueId()))));
    }

    private UUID uploadVerificationImage(AuthUserDto owner, String filename, boolean withLimaGps) throws Exception {
        byte[] img = createSampleImage(withLimaGps ? "jpg" : "png", 80, 60);
        if (withLimaGps) {
            img = jpegWithLimaGps(img);
        }
        var init = fileService.initUpload(owner, "190.1.1.1", "JUnit",
                new UploadInitRequest("OWNER_VERIFICATION", owner.id(), "verificacion", filename,
                        withLimaGps ? "image/jpeg" : "image/png", (long) img.length, 1, "CHUNKED_API"));
        fileService.uploadChunk(owner, "190.1.1.1", init.fileId(), 0, img);
        return fileService.completeUpload(owner, "190.1.1.1", "JUnit", init.fileId()).id();
    }

    private static byte[] createSampleImage(String format, int w, int h) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(22, 163, 74));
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
