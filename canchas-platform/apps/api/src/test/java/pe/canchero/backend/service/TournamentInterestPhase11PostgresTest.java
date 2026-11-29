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
import pe.canchero.backend.web.controller.TournamentInterestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pe.canchero.backend.it.PostgresTestSupport.*;

class TournamentInterestPhase11PostgresTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-11-27T18:00:00Z"), LIMA);

    private JdbcTemplate jdbc;
    private MockMvc mvc;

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
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261127140000_torneos_interes_fase11.sql")));

        TournamentInterestService service = new TournamentInterestService(jdbc, FIXED_CLOCK);
        AuthTokenService tokenService = new AuthTokenService("test-fase11-secret-key-canchero-token-xyz-123456");
        mvc = MockMvcBuilders.standaloneSetup(new TournamentInterestController(service))
                .addInterceptors(new ApiAuthorizationInterceptor(tokenService, new AuthService(jdbc, tokenService)))
                .build();
    }

    @Test
    void registersInterestAndHandlesCaseInsensitiveDuplicatesIdempotently() throws Exception {
        mvc.perform(post("/api/tournaments/interest")
                        .with(req -> {
                            req.setRemoteAddr("190.10.2.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correo\":\"Jugador@Example.com\",\"deporte\":\"futbol-7\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.registered").value(true))
                .andExpect(jsonPath("$.alreadyRegistered").value(false))
                .andExpect(jsonPath("$.deporte").value("Fútbol 7"));

        mvc.perform(post("/api/tournaments/interest")
                        .with(req -> {
                            req.setRemoteAddr("190.10.2.1");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correo\":\"  jugador@example.com  \",\"deporte\":\"Fútbol 7\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alreadyRegistered").value(true));

        assertEquals(1, jdbc.queryForObject("select count(*) from public.torneo_interes", Integer.class));
    }

    @Test
    void validatesEmailAndSportWhitelistAndEnforcesIpRateLimit() throws Exception {
        mvc.perform(post("/api/tournaments/interest")
                        .with(req -> {
                            req.setRemoteAddr("190.10.2.9");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correo\":\"invalido\",\"deporte\":\"Fútbol 5\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(post("/api/tournaments/interest")
                        .with(req -> {
                            req.setRemoteAddr("190.10.2.9");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correo\":\"ana@example.com\",\"deporte\":\"Ajedrez\"}"))
                .andExpect(status().isBadRequest());

        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/tournaments/interest")
                            .with(req -> {
                                req.setRemoteAddr("190.10.2.9");
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"correo\":\"ana" + i + "@example.com\",\"deporte\":\"Pádel\"}"))
                    .andExpect(status().isCreated());
        }

        // Las 2 peticiones inválidas anteriores también contaron en la ventana (total 5) -> 6.ª petición da 429
        mvc.perform(post("/api/tournaments/interest")
                        .with(req -> {
                            req.setRemoteAddr("190.10.2.9");
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"correo\":\"extra@example.com\",\"deporte\":\"Vóley\"}"))
                .andExpect(status().isTooManyRequests());
    }
}
