package pe.canchero.backend.it;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.BookingRequest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static pe.canchero.backend.it.PostgresTestSupport.*;

/** Beneficios Premium: 30 días de anticipación (vs 14) y cancelar hasta 6 h antes (vs 24 h). */
class PostgresPremiumBookingRulesTest {

    private static final AuthUserDto PREMIUM_1 = new AuthUserDto(PLAYER_1.id(), PLAYER_1.nombre(),
            PLAYER_1.email(), PLAYER_1.telefono(), "userPremium");

    private JdbcTemplate jdbc;

    @BeforeAll
    static void requirePostgres() {
        PostgresTestServer.requireAvailable();
    }

    @BeforeEach
    void resetDatabase() {
        PostgresTestServer.resetSchema();
        jdbc = PostgresTestSupport.jdbc();
        PostgresTestSupport.seedTwoVenues(jdbc);
    }

    private static BookingRequest bookingOn(String fecha, AuthUserDto player, String key) {
        return new BookingRequest("Cancha", "Sede", String.valueOf(VENUE_A), String.valueOf(COURT_A),
                player.id(), fecha, BOOKING_SLOT, BOOKING_TOTAL, "tarjeta", List.of(), null, key);
    }

    @Test
    void onlyPremiumCanBookBeyondFourteenDays() {
        try (var app = PostgresTestSupport.newApp()) {
            // CLOCK = 2026-10-21 en Lima: 2026-11-13 (viernes, día en que abre la sede de prueba) está a 23 días.
            var ex = assertThrows(ResponseStatusException.class,
                    () -> app.data().createBooking(bookingOn("2026-11-13", PLAYER_1, "far-normal"), PLAYER_1, "far-normal"));
            assertEquals(HttpStatus.BAD_REQUEST, ex.getStatusCode());

            assertEquals("Confirmada",
                    app.data().createBooking(bookingOn("2026-11-13", PREMIUM_1, "far-premium"), PREMIUM_1, "far-premium").status());
        }
    }

    @Test
    void premiumCanCancelLaterThanRegularPlayer() {
        try (var app = PostgresTestSupport.newApp()) {
            int id = Integer.parseInt(app.data().createBooking(
                    booking(String.valueOf(COURT_A), VENUE_A, PLAYER_1, "late-cancel"), PLAYER_1, "late-cancel").id());
            // Partido a ~21 h del reloj de prueba (2026-10-21 14:30 Lima).
            jdbc.update("update reserva set fecha_reserva = date '2026-10-22', hora_inicio = time '12:00', hora_fin = time '13:00' where id_reserva = ?", id);

            var ex = assertThrows(ResponseStatusException.class, () -> app.data().cancelBooking(id, PLAYER_1));
            assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());

            assertEquals("Cancelada", app.data().cancelBooking(id, PREMIUM_1).orElseThrow().status());
        }
    }
}
