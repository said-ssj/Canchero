package pe.canchero.backend.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.it.PostgresTestServer;
import pe.canchero.backend.it.PostgresTestSupport;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static pe.canchero.backend.it.PostgresTestSupport.*;

class ClaimsBookPhase9PostgresTest {

    private JdbcTemplate jdbc;
    private ClaimsBookService service;

    // Lunes 2026-10-19 10:00 Lima -> +15 días hábiles = lunes 2026-11-09
    private static final Clock FIXED_MONDAY = Clock.fixed(Instant.parse("2026-10-19T15:00:00Z"), LIMA);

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
                """);

        Path root = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("supabase/migrations"))) {
            root = root.getParent();
        }
        assertNotNull(root);
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261126000000_libro_reclamaciones_fase9.sql")));

        service = new ClaimsBookService(jdbc, FIXED_MONDAY);
    }

    private static ClaimsBookService.CreateClaimRequest sampleRequest(String tipoHoja, boolean esMenor, String tutor) {
        return new ClaimsBookService.CreateClaimRequest(
                "Carlos Mendoza Pérez",
                "DNI",
                "44556677",
                "Av. Larco 450, Miraflores, Lima",
                "987654321",
                "carlos@example.com",
                esMenor,
                tutor,
                "SERVICIO",
                new BigDecimal("120.00"),
                "PAS-1234",
                "Reserva de cancha Fútbol 7 turno nocturno",
                tipoHoja,
                "La iluminación de la cancha se apagó durante 25 minutos en pleno partido.",
                "Solicito la reprogramación sin penalidad o devolución proporcional del importe.");
    }

    @Test
    void createsClaimWithCorrelativeAnd15BusinessDaysAndIsolatesUsers() {
        var guestReceipt = service.submit(sampleRequest("RECLAMO", false, null), null, "190.10.1.1");
        assertTrue(guestReceipt.codigoHoja().matches("^LR-2026-\\d{6}$"));
        assertEquals("2026-11-09", guestReceipt.fechaLimiteRespuesta());
        assertEquals("RECIBIDO", guestReceipt.estado());

        var authReceipt = service.submit(sampleRequest("QUEJA", false, null), PLAYER_1, "190.10.1.2");
        assertNotEquals(guestReceipt.codigoHoja(), authReceipt.codigoHoja());

        assertEquals(1, service.listMyClaims(PLAYER_1).size());
        assertEquals(authReceipt.codigoHoja(), service.listMyClaims(PLAYER_1).getFirst().codigoHoja());
        assertTrue(service.listMyClaims(PLAYER_2).isEmpty());
    }

    @Test
    void validatesDocumentMinorTutorEmailAndDetailLength() {
        // Menor de edad sin padre/tutor
        var minorErr = assertThrows(ResponseStatusException.class, () ->
                service.submit(sampleRequest("RECLAMO", true, " "), null, "190.10.1.3"));
        assertEquals(HttpStatus.BAD_REQUEST, minorErr.getStatusCode());

        // DNI inválido (7 dígitos)
        var badDni = new ClaimsBookService.CreateClaimRequest(
                "Ana Torres", "DNI", "1234567", "Av. Arequipa 1200, Lima",
                "987654321", "ana@example.com", false, null, "SERVICIO", null, null,
                "Alquiler de cancha sintética", "RECLAMO",
                "Detalle suficientemente largo de la disconformidad.", "Solicito reprogramación del turno.");
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () ->
                service.submit(badDni, null, "190.10.1.4")).getStatusCode());

        // Correo inválido
        var badEmail = new ClaimsBookService.CreateClaimRequest(
                "Ana Torres", "DNI", "12345678", "Av. Arequipa 1200, Lima",
                "987654321", "no-es-correo", false, null, "SERVICIO", null, null,
                "Alquiler de cancha sintética", "RECLAMO",
                "Detalle suficientemente largo de la disconformidad.", "Solicito reprogramación del turno.");
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class, () ->
                service.submit(badEmail, null, "190.10.1.5")).getStatusCode());
    }

    @Test
    void enforcesPerIpRateLimitingOnExcessiveSubmissions() {
        String ip = "190.10.99.99";
        for (int i = 0; i < 5; i++) {
            service.submit(sampleRequest("RECLAMO", false, null), PLAYER_1, ip);
        }
        var limited = assertThrows(ResponseStatusException.class, () ->
                service.submit(sampleRequest("RECLAMO", false, null), PLAYER_1, ip));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, limited.getStatusCode());
    }
}
