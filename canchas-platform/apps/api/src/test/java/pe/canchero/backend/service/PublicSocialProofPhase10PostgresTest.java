package pe.canchero.backend.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.canchero.backend.config.ApiAuthorizationInterceptor;
import pe.canchero.backend.it.PostgresTestServer;
import pe.canchero.backend.it.PostgresTestSupport;
import pe.canchero.backend.web.controller.CatalogController;
import pe.canchero.backend.web.controller.ReviewController;

import java.time.Clock;
import java.time.Instant;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.canchero.backend.it.PostgresTestSupport.*;

class PublicSocialProofPhase10PostgresTest {

    // 2026-10-22 14:30:00 Lima
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-10-22T19:30:00Z"), LIMA);

    private JdbcTemplate jdbc;
    private VenueService venueService;
    private BookingService bookingService;
    private AuthTokenService tokenService;
    private MockMvc mvc;
    private String tokenPlayer1;
    private String tokenPlayer2;

    @BeforeEach
    void setup() throws Exception {
        PostgresTestServer.requireAvailable();
        PostgresTestServer.resetSchema();
        jdbc = PostgresTestSupport.jdbc();
        seedTwoVenues(jdbc);

        jdbc.execute("""
                alter table public.sede
                    add column if not exists estado_verificacion text not null default 'BORRADOR'
                """);
        jdbc.execute("""
                create table if not exists public.resena (
                    id_resena serial primary key,
                    id_sede integer not null references public.sede(id_sede),
                    id_cliente uuid not null references public.cliente(id_cliente),
                    id_reserva integer references public.reserva(id_reserva),
                    puntuacion integer not null,
                    comentario text,
                    es_sintetica boolean default false,
                    estado char(1) default 'A',
                    fecha_creacion timestamp default current_timestamp,
                    usucre varchar(40),
                    pccre varchar(40)
                )
                """);
        jdbc.execute("alter table public.resena add column if not exists es_sintetica boolean default false");

        // Ajustar verificaciones: VENUE_A verificada en Lima, VENUE_B en revisión (no debe contar)
        jdbc.update("update sede set estado_verificacion = 'VERIFICADA' where id_sede = ?", VENUE_A);
        jdbc.update("update sede set estado_verificacion = 'EN_REVISION' where id_sede = ?", VENUE_B);

        // Segunda cancha en Sede A (activa) + cancha en Arequipa verificada
        jdbc.update("""
                insert into cancha (id_cancha, id_sede, id_tipo_cancha, nombre_numero, techada, superficie, estado, usucre, pccre)
                values (102, ?, 1, 'Cancha A2', false, 'Grass Sintetico', 'A', 'SEED', 'TEST')
                """, VENUE_A);

        jdbc.update("insert into departamento (id_departamento, nombre, estado) values (2, 'Arequipa', 'A')");
        jdbc.update("insert into provincia (id_provincia, id_departamento, nombre, estado) values (2, 2, 'Arequipa', 'A')");
        jdbc.update("insert into distrito (id_distrito, id_provincia, nombre, estado) values (2, 2, 'Cayma', 'A')");
        jdbc.update("""
                insert into sede (id_sede, id_dueno, id_distrito, nombre, direccion, telefono, estado, estado_verificacion, usucre, pccre)
                values (30, ?, 2, 'Sede Arequipa', 'Av. Ejercito 300', '900000099', 'A', 'VERIFICADA', 'SEED', 'TEST')
                """, OWNER_B_ID);
        jdbc.update("""
                insert into cancha (id_cancha, id_sede, id_tipo_cancha, nombre_numero, techada, superficie, estado, usucre, pccre)
                values (301, 30, 1, 'Cancha Misti', false, 'Grass Sintetico', 'A', 'SEED', 'TEST')
                """, new Object[0]);

        // Reservas reales:
        // 501: PLAYER_1 en VENUE_A, Completada y ya jugada (2026-10-20 18:00-19:00)
        jdbc.update("""
                insert into reserva (id_reserva, id_cliente, id_cancha, id_estado_reserva, id_usuario,
                                     fecha_reserva, hora_inicio, hora_fin, monto_total, adelanto, saldo, codigo_pase, estado)
                values (501, ?, ?, 3, ?, '2026-10-20', '18:00:00', '19:00:00', 90.00, 90.00, 0.00, 'PAS-501', 'A')
                """, CLIENT_1_ID, COURT_A, PLAYER_1_ID);

        // 502: PLAYER_2 en VENUE_A, marcada Completada pero fecha FUTURA (2026-10-25 -> no jugada aún)
        jdbc.update("""
                insert into reserva (id_reserva, id_cliente, id_cancha, id_estado_reserva, id_usuario,
                                     fecha_reserva, hora_inicio, hora_fin, monto_total, adelanto, saldo, codigo_pase, estado)
                values (502, ?, ?, 3, ?, '2026-10-25', '18:00:00', '19:00:00', 90.00, 90.00, 0.00, 'PAS-502', 'A')
                """, CLIENT_2_ID, COURT_A, PLAYER_2_ID);

        // 503: PLAYER_2 en VENUE_A, Confirmada solamente (no completada)
        jdbc.update("""
                insert into reserva (id_reserva, id_cliente, id_cancha, id_estado_reserva, id_usuario,
                                     fecha_reserva, hora_inicio, hora_fin, monto_total, adelanto, saldo, codigo_pase, estado)
                values (503, ?, ?, 2, ?, '2026-10-20', '20:00:00', '21:00:00', 90.00, 45.00, 45.00, 'PAS-503', 'A')
                """, CLIENT_2_ID, COURT_A, PLAYER_2_ID);

        // Reseña sintética en VENUE_A que nunca debe mostrarse ni contarse como reseña real
        jdbc.update("""
                insert into resena (id_sede, id_cliente, id_reserva, puntuacion, comentario, es_sintetica, estado, usucre, pccre)
                values (?, ?, null, 5, 'Reseña demo sintética', true, 'A', 'SEED', 'TEST')
                """, VENUE_A, CLIENT_2_ID);

        venueService = new VenueService(jdbc, FIXED_CLOCK);
        bookingService = new BookingService(jdbc, venueService, FIXED_CLOCK);
        tokenService = new AuthTokenService("test-fase10-secret-key-canchero-token-xyz-123456");
        tokenPlayer1 = tokenService.issue(PLAYER_1_ID, true);
        tokenPlayer2 = tokenService.issue(PLAYER_2_ID, true);

        mvc = MockMvcBuilders.standaloneSetup(
                        new CatalogController(venueService),
                        new ReviewController(bookingService))
                .addInterceptors(new ApiAuthorizationInterceptor(tokenService, new AuthService(jdbc, tokenService)))
                .build();
    }

    @Test
    void publicStatsComputesRealDatabaseCountsWithoutInventedTestimonials() throws Exception {
        mvc.perform(get("/api/catalog/public-stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stage").value("early"))
                .andExpect(jsonPath("$.verifiedVenues").value(2)) // VENUE_A (Lima) + Sede 30 (Arequipa); VENUE_B es EN_REVISION
                .andExpect(jsonPath("$.verifiedCourts").value(3)) // 2 en Lima + 1 en Arequipa
                .andExpect(jsonPath("$.verifiedVenuesLima").value(1))
                .andExpect(jsonPath("$.verifiedCourtsLima").value(2))
                .andExpect(jsonPath("$.completedBookings").value(2))
                .andExpect(jsonPath("$.registeredPlayers").value(2))
                .andExpect(jsonPath("$.verifiedReviews").value(0)) // Sintética excluida
                .andExpect(jsonPath("$.testimonials", hasSize(0)));
    }

    @Test
    void reviewEligibilityRequiresAuthAndCompletedPlayedMatch() throws Exception {
        mvc.perform(get("/api/reviews/sede/10/eligibility"))
                .andExpect(status().isUnauthorized());

        // Player 1 sí jugó (reserva 501 el 2026-10-20)
        mvc.perform(get("/api/reviews/sede/10/eligibility")
                        .header("Authorization", "Bearer " + tokenPlayer1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(true))
                .andExpect(jsonPath("$.eligibleBookings", hasSize(1)))
                .andExpect(jsonPath("$.eligibleBookings[0].bookingId").value("501"));

        // Player 2 no tiene partido pasado completado (502 es futuro y 503 sigue Confirmada)
        mvc.perform(get("/api/reviews/sede/10/eligibility")
                        .header("Authorization", "Bearer " + tokenPlayer2))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.eligibleBookings", hasSize(0)));
    }

    @Test
    void reviewRejectsFutureMatchAndMarksPlayedReviewAsVerifiedAndExcludesSynthetic() throws Exception {
        // Reseña sintética no debe aparecer en listado público
        mvc.perform(get("/api/reviews/sede/10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        // Player 2 intenta calificar 502 (fecha futura respecto a FIXED_CLOCK 2026-10-22)
        mvc.perform(post("/api/reviews")
                        .header("Authorization", "Bearer " + tokenPlayer2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "venueId": 10,
                                  "bookingId": "502",
                                  "puntuacion": 5,
                                  "comentario": "Partido futuro aún no jugado"
                                }
                                """))
                .andExpect(status().isBadRequest());

        // Player 1 califica su partido jugado 501 -> creado como reseña verificada
        mvc.perform(post("/api/reviews")
                        .header("Authorization", "Bearer " + tokenPlayer1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "venueId": 10,
                                  "bookingId": "501",
                                  "puntuacion": 5,
                                  "comentario": "Muy buen gras e iluminación nocturna"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificada").value(true))
                .andExpect(jsonPath("$.canchaNombre").value("Cancha A"));

        // Tras calificar 501, ya no tiene reservas pendientes de calificar
        mvc.perform(get("/api/reviews/sede/10/eligibility")
                        .header("Authorization", "Bearer " + tokenPlayer1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(false));

        // El contador público de reseñas verificadas sube a 1
        mvc.perform(get("/api/catalog/public-stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verifiedReviews").value(1));
    }
}
