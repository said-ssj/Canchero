package pe.canchero.backend.service;

import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import pe.canchero.backend.config.PasswordUtil;
import pe.canchero.backend.web.dto.LoginRequest;
import pe.canchero.backend.web.dto.RegisterRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pe.canchero.backend.config.ApiAuthorizationInterceptor;
import pe.canchero.backend.web.controller.AuthController;
import java.time.Clock;
import java.time.ZoneOffset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

class DatabaseAuthServiceTest {
    private JdbcTemplate jdbc;
    private AuthService service;
    private final UUID owner = UUID.randomUUID();

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;MODE=PostgreSQL", "sa", ""));
        jdbc.execute("create table rol (id_rol int primary key, nombre varchar, estado varchar)");
        jdbc.execute("create table usuario (id_usuario uuid primary key, id_rol int, nombre varchar, correo varchar unique, telefono varchar, password_hash varchar, estado varchar, usucre varchar, pccre varchar, intentos_fallidos int not null default 0, bloqueo_hasta timestamp with time zone, reset_token_hash varchar, reset_expira timestamp with time zone)");
        jdbc.execute("create table aceptacion_documento_legal (id_usuario uuid, documento varchar, version varchar, aceptado_en timestamp with time zone default current_timestamp)");
        jdbc.update("insert into rol values (1, 'admin', 'A'), (2, 'cliente', 'A')");
        jdbc.update("insert into usuario (id_usuario,id_rol,nombre,correo,password_hash,estado) values (?,1,'Dueno','dueno@canchero.pe',?,'A')", owner, PasswordUtil.hash("unit-test-only-password"));
        service = new AuthService(jdbc, new AuthTokenService("unit-test-only-secret"));
    }

    @Test
    void usesCorreoAndReturnsTheExistingOwnerIdentity() {
        var auth = service.login(new LoginRequest(" DUENO@CANCHERO.PE ", "unit-test-only-password")).orElseThrow();
        assertEquals(owner.toString(), auth.user().id());
        assertEquals("dueno@canchero.pe", auth.user().email());
        assertEquals(owner, new AuthTokenService("unit-test-only-secret").verify(auth.token()));
        assertEquals(owner.toString(), service.currentUser(owner).orElseThrow().id());
    }

    @Test
    void ownerValidationReleasesItsConnectionBeforeCheckingApproval() throws Exception {
        jdbc.update("insert into rol values (3,'dueno','A')");
        jdbc.update("update usuario set id_rol=3 where id_usuario=?",owner);
        OwnerApprovalTestSupport.approve(jdbc,owner);
        var config=new com.zaxxer.hikari.HikariConfig();
        config.setDataSource(jdbc.getDataSource());
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(1);
        config.setConnectionTimeout(300);
        try(var pool=new com.zaxxer.hikari.HikariDataSource(config)) {
            var pooledService=new AuthService(new JdbcTemplate(pool),new AuthTokenService("unit-test-only-secret"));
            assertEquals("dueno",pooledService.currentUser(owner).orElseThrow().rol());
            try(var executor=java.util.concurrent.Executors.newFixedThreadPool(4)) {
                var tasks=new java.util.ArrayList<java.util.concurrent.Future<String>>();
                for(int i=0;i<8;i++) tasks.add(executor.submit(()->pooledService.currentUser(owner).orElseThrow().rol()));
                for(var task:tasks) assertEquals("dueno",task.get(5,java.util.concurrent.TimeUnit.SECONDS));
            }
            jdbc.update("update verificacion_dueno_solicitud set estado='SUSPENDIDA'");
            assertEquals("cliente",pooledService.currentUser(owner).orElseThrow().rol());
        }
    }

    @Test
    void localPresentationRestoresExistingOwnersWithoutGrantingRolesToPlayers() {
        jdbc.update("insert into rol values (3,'dueno','A')");
        jdbc.update("update usuario set id_rol=3 where id_usuario=?", owner);
        assertEquals("cliente", service.currentUser(owner).orElseThrow().rol());
        var local = new org.springframework.mock.env.MockEnvironment()
                .withProperty("APP_ENVIRONMENT", "development")
                .withProperty("server.address", "127.0.0.1")
                .withProperty("CANCHERO_LOCAL_CATALOG_PREVIEW", "true")
                .withProperty("CANCHERO_LOCAL_OWNER_PREVIEW", "true");
        service.configureLocalOwnerPreview(local);
        var user = service.currentUser(owner).orElseThrow();
        assertEquals("dueno", user.rol());
        assertTrue(user.localOwnerPreview());
        assertFalse(user.verificacionDuenoRequerida());
        UUID anotherOwner = UUID.randomUUID();
        jdbc.update("insert into usuario(id_usuario,id_rol,nombre,correo,estado) values (?,3,'Otro dueño','other-owner@example.test','A')", anotherOwner);
        assertEquals("dueno", service.currentUser(anotherOwner).orElseThrow().rol());
        assertTrue(service.currentUser(anotherOwner).orElseThrow().localOwnerPreview());
        OwnerApprovalTestSupport.approve(jdbc, owner);
        jdbc.update("update verificacion_dueno_solicitud set estado='SUSPENDIDA' where id_usuario=?", owner);
        assertEquals("cliente", service.currentUser(owner).orElseThrow().rol());
        assertFalse(service.currentUser(owner).orElseThrow().localOwnerPreview());
        jdbc.update("delete from verificacion_dueno_solicitud where id_usuario=?", owner);
        jdbc.update("update usuario set id_rol=2 where id_usuario=?", owner);
        assertEquals("cliente", service.currentUser(owner).orElseThrow().rol());
        assertFalse(service.currentUser(owner).orElseThrow().localOwnerPreview());
        jdbc.update("update usuario set id_rol=3 where id_usuario=?", owner);
        local.withProperty("CANCHERO_LOCAL_OWNER_PREVIEW", "false");
        service.configureLocalOwnerPreview(local);
        assertEquals("cliente", service.currentUser(owner).orElseThrow().rol());
        local.withProperty("CANCHERO_LOCAL_OWNER_PREVIEW", "true");
        local.withProperty("APP_ENVIRONMENT", "production");
        assertThrows(IllegalStateException.class, () -> service.configureLocalOwnerPreview(local));
        local.withProperty("APP_ENVIRONMENT", "development").withProperty("server.address", "0.0.0.0");
        assertThrows(IllegalStateException.class, () -> service.configureLocalOwnerPreview(local));
    }

    @Test
    void rejectsIncorrectPasswordInactiveUserAndInactiveRole() {
        assertEquals(401, statusOf(new LoginRequest("dueno@canchero.pe", "wrong")));
        jdbc.update("update usuario set estado='I'");
        assertTrue(service.login(new LoginRequest("dueno@canchero.pe", "unit-test-only-password")).isEmpty());
        assertTrue(service.currentUser(owner).isEmpty());
        jdbc.update("update usuario set estado='A'");
        jdbc.update("update rol set estado='I' where id_rol=1");
        assertTrue(service.login(new LoginRequest("dueno@canchero.pe", "unit-test-only-password")).isEmpty());
        assertTrue(service.currentUser(owner).isEmpty());
    }

    @Test
    void cincoFallosDanEsperaYDiezBloqueanHastaCambiarClave() {
        var mala = new LoginRequest("dueno@canchero.pe", "wrong");
        var buena = new LoginRequest("dueno@canchero.pe", "unit-test-only-password");
        for (int i = 1; i <= 4; i++) assertEquals(401, statusOf(mala));
        assertEquals(429, statusOf(mala));                 // 5.º fallo: espera de 30 s
        assertEquals(429, statusOf(buena));                // ni la clave correcta pasa durante la espera
        jdbc.update("update usuario set bloqueo_hasta = now() - interval '1' second");
        for (int i = 6; i <= 9; i++) assertEquals(401, statusOf(mala));
        assertEquals(423, statusOf(mala));                 // 10.º fallo: bloqueada
        jdbc.update("update usuario set bloqueo_hasta = null");
        assertEquals(423, statusOf(buena));                // sigue bloqueada sin importar el tiempo
        jdbc.update("update usuario set intentos_fallidos = 0, bloqueo_hasta = null"); // desbloqueo de soporte
        assertTrue(service.login(buena).isPresent());
    }

    @Test
    void recuperarClaveConEnlaceDeUnSoloUsoYDesbloquea() {
        jdbc.update("update usuario set intentos_fallidos = 10");               // cuenta bloqueada
        assertTrue(service.requestPasswordReset("nadie@canchero.pe").isEmpty());
        String token = service.requestPasswordReset(" DUENO@canchero.pe ").orElseThrow();
        assertTrue(service.requestPasswordReset("dueno@canchero.pe").isEmpty()); // no reemplaza un enlace vigente
        assertNotEquals(token, jdbc.queryForObject("select reset_token_hash from usuario", String.class));
        assertEquals(400, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.resetPassword(token, "corta")).getStatusCode().value());
        service.resetPassword(token, "nueva-clave-segura");
        assertTrue(service.login(new LoginRequest("dueno@canchero.pe", "nueva-clave-segura")).isPresent());
        assertEquals(400, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.resetPassword(token, "otra-clave-segura")).getStatusCode().value()); // un solo uso
        String vencido = service.requestPasswordReset("dueno@canchero.pe").orElseThrow();
        jdbc.update("update usuario set reset_expira = now() - interval '1' second");
        assertEquals(400, assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.resetPassword(vencido, "otra-clave-segura")).getStatusCode().value());
    }

    @Test
    void unAciertoReiniciaElContador() {
        var mala = new LoginRequest("dueno@canchero.pe", "wrong");
        for (int i = 1; i <= 4; i++) assertEquals(401, statusOf(mala));
        assertTrue(service.login(new LoginRequest("dueno@canchero.pe", "unit-test-only-password")).isPresent());
        assertEquals(0, jdbc.queryForObject("select intentos_fallidos from usuario", Integer.class));
    }

    private int statusOf(LoginRequest request) {
        return assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> service.login(request))
                .getStatusCode().value();
    }

    @Test
    void registersUsingCorreoWithoutAParallelEmailColumn() {
        var auth = service.register(new RegisterRequest("Jugador", "jugador@example.test", "", "cliente", "unit-test-only-password")).orElseThrow();
        assertEquals("jugador@example.test", auth.user().email());
        assertEquals("cliente", auth.user().rol());
        assertEquals(2, jdbc.queryForObject(
                "select count(*) from aceptacion_documento_legal where id_usuario = ?",
                Integer.class, UUID.fromString(auth.user().id())));
    }

    @Test
    void registerRejectsMissingLegalAcceptanceBeforeCreatingTheAccount() {
        var request = new RegisterRequest(
                "Jugador", "sin-aceptacion@example.test", "", "cliente", "unit-test-only-password",
                false, true, RegisterRequest.TERMS_VERSION, RegisterRequest.PRIVACY_VERSION);

        var error = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.register(request));

        assertEquals(400, error.getStatusCode().value());
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from usuario where correo = ?",
                Integer.class, "sin-aceptacion@example.test"));
    }

    @Test
    void publicOwnerIntentAlwaysCreatesPlayerUntilIndependentApproval() {
        jdbc.update("insert into rol values (3,'dueno','A')");
        for(String role:java.util.List.of("dueno","dueño","owner","propietario")) {
            var registered=service.register(new RegisterRequest("Solicitante",UUID.randomUUID()+"@example.test","",role,"unit-test-only-password")).orElseThrow();
            assertEquals("cliente",registered.user().rol());
            assertEquals(2,jdbc.queryForObject("select id_rol from usuario where id_usuario=?",Integer.class,UUID.fromString(registered.user().id())));
        }
        for(String role:java.util.List.of("admin","superadmin","cajero","almacen")) {
            assertEquals(400,assertThrows(org.springframework.web.server.ResponseStatusException.class,()->service.register(
                new RegisterRequest("Solicitante",UUID.randomUUID()+"@example.test","",role,"unit-test-only-password"))).getStatusCode().value());
        }
    }

    @Test
    void storedOwnerCannotEnterPanelWithoutCurrentFiveLayerApproval() throws Exception {
        jdbc.update("insert into rol values (3,'dueno','A')");
        jdbc.update("update usuario set id_rol=3 where id_usuario=?",owner);
        var token=service.login(new LoginRequest("dueno@canchero.pe","unit-test-only-password")).orElseThrow();
        assertEquals("cliente",token.user().rol());
        assertEquals("cliente",service.currentUser(owner).orElseThrow().rol());
        assertTrue(service.currentUser(owner).orElseThrow().verificacionDuenoRequerida());
        // Incluso con una sede cuyo dueño sea esa misma cuenta, no se interpreta como personal autorizado.
        jdbc.execute("create table sede(id_sede int primary key,id_dueno uuid,estado varchar)");
        jdbc.update("insert into sede values(1,?,'A')",owner);
        assertFalse(service.hasStaffAssignment(token.user()));
        var panel=MockMvcBuilders.standaloneSetup(new PanelProbe())
            .addInterceptors(new ApiAuthorizationInterceptor(new AuthTokenService("unit-test-only-secret"),service)).build();
        panel.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/cash/approval-probe")
            .header("Authorization","Bearer "+token.token())).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isForbidden());
        OwnerApprovalTestSupport.approve(jdbc,owner);
        assertEquals("dueno",service.currentUser(owner).orElseThrow().rol());
        assertFalse(service.currentUser(owner).orElseThrow().verificacionDuenoRequerida());
        panel.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/cash/approval-probe")
            .header("Authorization","Bearer "+token.token())).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        jdbc.update("update verificacion_dueno_solicitud set checklist_capa4_cobro=false");
        assertEquals("cliente",service.currentUser(owner).orElseThrow().rol());
        jdbc.update("update verificacion_dueno_solicitud set checklist_capa4_cobro=true,estado='SUSPENDIDA'");
        assertEquals("cliente",service.currentUser(owner).orElseThrow().rol());
    }

    @Test
    void legacyOwnerCreatedBeforeCutoffEntersPanelDirectlyWithoutVerification() throws Exception {
        jdbc.execute("alter table usuario add column if not exists feccre timestamp with time zone default current_timestamp");
        jdbc.update("insert into rol values (3,'dueno','A')");
        UUID legacyOwner = UUID.randomUUID();
        // Creado antes de la fecha de corte
        jdbc.update("insert into usuario (id_usuario,id_rol,nombre,correo,password_hash,estado,feccre) values (?,3,'Dueno Antiguo','antiguo@canchero.pe',?,'A',?)",
                legacyOwner, PasswordUtil.hash("unit-test-only-password"), java.sql.Timestamp.from(java.time.Instant.parse("2026-11-20T12:00:00Z")));
        var token = service.login(new LoginRequest("antiguo@canchero.pe", "unit-test-only-password")).orElseThrow();
        assertEquals("dueno", token.user().rol());
        assertFalse(token.user().verificacionDuenoRequerida());
        assertEquals("dueno", service.currentUser(legacyOwner).orElseThrow().rol());
        assertFalse(service.currentUser(legacyOwner).orElseThrow().verificacionDuenoRequerida());
        assertTrue(OwnerApprovalPolicy.approved(jdbc, legacyOwner));
        assertFalse(OwnerApprovalPolicy.unapprovedStoredOwner(jdbc, legacyOwner));
    }

    @org.springframework.web.bind.annotation.RestController
    static class PanelProbe {
        @org.springframework.web.bind.annotation.GetMapping("/api/cash/approval-probe")
        public java.util.Map<String,String> panel() { return java.util.Map.of("status","ok"); }
    }

    private MockMvc refreshMvc(AuthTokenService tokens) {
        return MockMvcBuilders.standaloneSetup(new AuthController(service, tokens, new LoginIpLimiter(), new MailService("", "test@canchero.pe", "http://localhost")))
                .addInterceptors(new ApiAuthorizationInterceptor(tokens, service)).build();
    }

    @Test
    void loginHonorsExplicitPolicyAndLegacyDefaults() throws Exception {
        service = new AuthService(jdbc, AuthTokenServiceTest.at(AuthTokenServiceTest.NOW));
        ObjectMapper mapper = new ObjectMapper();
        for (String policy : new String[]{"", ",\"rememberMe\":null", ",\"rememberMe\":true", ",\"rememberMe\":false"}) {
            LoginRequest request = mapper.readValue("{\"email\":\"dueno@canchero.pe\",\"password\":\"unit-test-only-password\"" + policy + "}", LoginRequest.class);
            String token = service.login(request).orElseThrow().token();
            long ttl = policy.endsWith("false") ? 900 : 604800;
            assertEquals(owner, AuthTokenServiceTest.at(AuthTokenServiceTest.NOW.plusSeconds(ttl - 1)).verify(token));
            assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> AuthTokenServiceTest.at(AuthTokenServiceTest.NOW.plusSeconds(ttl)).verify(token));
        }
        assertTrue(new LoginRequest("email", "password").rememberMe());
    }

    @Test
    void refreshAllowsPlayerAndIgnoresBodyPolicy() throws Exception {
        jdbc.update("update usuario set id_rol=2");
        AuthTokenService tokens = AuthTokenServiceTest.at(AuthTokenServiceTest.NOW.plusSeconds(600));
        String token = AuthTokenServiceTest.at(AuthTokenServiceTest.NOW).issue(owner, false);
        String body = refreshMvc(tokens).perform(post("/api/auth/refresh")
                        .header("Authorization", "Bearer " + token).contentType("application/json")
                        .content("{\"rememberMe\":true,\"userId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(owner.toString()))
                .andExpect(jsonPath("$.user.rol").value("cliente"))
                .andReturn().getResponse().getContentAsString();
        String renewed = new ObjectMapper().readTree(body).get("token").asText();
        assertNotEquals(token, renewed);
        assertEquals(owner, AuthTokenServiceTest.at(AuthTokenServiceTest.NOW.plusSeconds(1499)).verify(renewed));
        assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> AuthTokenServiceTest.at(AuthTokenServiceTest.NOW.plusSeconds(1500)).verify(renewed));
    }

    @Test
    void refreshRejectsMissingInvalidExpiredAndInactiveSessions() throws Exception {
        AuthTokenService tokens = AuthTokenServiceTest.at(AuthTokenServiceTest.NOW);
        MockMvc mvc = refreshMvc(tokens);
        mvc.perform(post("/api/auth/refresh")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Basic invalid")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        String expired = new AuthTokenService(AuthTokenServiceTest.SECRET,
                Clock.fixed(AuthTokenServiceTest.NOW.minusSeconds(900), ZoneOffset.UTC)).issue(owner, false);
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + expired)).andExpect(status().isUnauthorized());
        String token = tokens.issue(owner, true);
        jdbc.update("update usuario set estado='I'");
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        jdbc.update("update usuario set estado='A'");
        jdbc.update("update rol set estado='I' where id_rol=1");
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
        jdbc.update("update rol set estado='A' where id_rol=1");
        jdbc.update("delete from usuario");
        mvc.perform(post("/api/auth/refresh").header("Authorization", "Bearer " + token)).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshAcceptsLegacyTokenWithoutBody() throws Exception {
        String legacy = AuthTokenServiceTest.signed(owner + ":" + AuthTokenServiceTest.NOW.plusSeconds(900).getEpochSecond());
        String body = refreshMvc(AuthTokenServiceTest.at(AuthTokenServiceTest.NOW)).perform(post("/api/auth/refresh")
                        .header("Authorization", "Bearer " + legacy))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(owner.toString()))
                .andReturn().getResponse().getContentAsString();
        String token = new ObjectMapper().readTree(body).get("token").asText();
        assertEquals(owner, AuthTokenServiceTest.at(AuthTokenServiceTest.NOW.plusSeconds(604799)).verify(token));
    }

    @Test
    void registerKeepsOwnerRequestsWithoutPanelPrivileges() throws Exception {
        MockMvc mvc = refreshMvc(new AuthTokenService("unit-test-only-secret"));
        jdbc.update("insert into rol values (3, 'dueño', 'A')");

        // Player registration with 'jugador'
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Carlos Jugador",
                            "email": "carlos.jugador@example.com",
                            "telefono": "999888777",
                            "rol": "jugador",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.email").value("carlos.jugador@example.com"))
                .andExpect(jsonPath("$.user.rol").value("cliente"));

        // Player registration with 'player'
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Pedro Player",
                            "email": "pedro.player@example.com",
                            "telefono": "999888778",
                            "rol": "player",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.rol").value("cliente"));

        // Owner registration with 'dueno'
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Mario Dueño",
                            "email": "mario.dueno@example.com",
                            "telefono": "999888779",
                            "rol": "dueno",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.rol").value("cliente"));

        // Owner registration with 'owner'
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Oscar Owner",
                            "email": "oscar.owner@example.com",
                            "telefono": "999888780",
                            "rol": "owner",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.rol").value("cliente"));

        // Default role when omitted or blank -> 'cliente'
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Default Player",
                            "email": "default.player@example.com",
                            "telefono": "999888781",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.rol").value("cliente"));
    }

    @Test
    void registerRejectsAdminAndPrivilegeEscalationAttemptsViaEndpointWithoutWriting() throws Exception {
        MockMvc mvc = refreshMvc(new AuthTokenService("unit-test-only-secret"));
        String[] privilegedRoles = new String[]{"admin", "administrador", "ADMIN", "ADMINISTRADOR", "admin_dueno", "dueno_admin", "superadmin", "root"};

        for (String privilegedRole : privilegedRoles) {
            String testEmail = "escalation." + privilegedRole.toLowerCase() + "@example.com";
            mvc.perform(post("/api/auth/register").contentType("application/json")
                    .content("""
                            {
                                "nombre": "Hacker Attempt",
                                "email": "%s",
                                "telefono": "999000111",
                                "rol": "%s",
                                "password": "valid-password-123",
                                "termsAccepted": true,
                                "privacyNoticeAcknowledged": true,
                                "termsVersion": "2026-11-17",
                                "privacyVersion": "2026-11-17"
                            }
                            """.formatted(testEmail, privilegedRole)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Rol de registro no permitido"));

            Integer count = jdbc.queryForObject("select count(*) from usuario where lower(correo) = ?", Integer.class, testEmail);
            assertEquals(0, count, "Privilege escalation attempt must not write to database: " + privilegedRole);
        }
    }

    @Test
    void registerRejectsUnknownAndInternalRolesViaEndpointWithoutWriting() throws Exception {
        MockMvc mvc = refreshMvc(new AuthTokenService("unit-test-only-secret"));
        String[] invalidRoles = new String[]{"operador", "cajero", "caja", "arbitrario", "guest", "undefined"};

        for (String invalidRole : invalidRoles) {
            String testEmail = "invalid." + invalidRole.toLowerCase() + "@example.com";
            mvc.perform(post("/api/auth/register").contentType("application/json")
                    .content("""
                            {
                                "nombre": "Invalid Role Attempt",
                                "email": "%s",
                                "telefono": "999000222",
                                "rol": "%s",
                                "password": "valid-password-123",
                                "termsAccepted": true,
                                "privacyNoticeAcknowledged": true,
                                "termsVersion": "2026-11-17",
                                "privacyVersion": "2026-11-17"
                            }
                            """.formatted(testEmail, invalidRole)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("Rol de registro no permitido"));

            Integer count = jdbc.queryForObject("select count(*) from usuario where lower(correo) = ?", Integer.class, testEmail);
            assertEquals(0, count, "Invalid role attempt must not write to database: " + invalidRole);
        }
    }

    @Test
    void registerRejectsWhenCatalogLacksRequestedRoleWithoutFallingBackToAdmin() throws Exception {
        MockMvc mvc = refreshMvc(new AuthTokenService("unit-test-only-secret"));
        // Make 'cliente' inactive so ONLY 'admin' (id_rol = 1) is active in the catalog
        jdbc.update("update rol set estado = 'I' where id_rol = 2");

        String testEmail = "no.fallback@example.com";
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "No Fallback Player",
                            "email": "%s",
                            "telefono": "999000333",
                            "rol": "jugador",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """.formatted(testEmail)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("El rol solicitado no se encuentra disponible"));

        // Crucial security check: Ensure the user was NEVER inserted with admin (id_rol = 1) or any role
        Integer count = jdbc.queryForObject("select count(*) from usuario where lower(correo) = ?", Integer.class, testEmail);
        assertEquals(0, count, "No user must be created when the requested role is unavailable");
    }

    @Test
    void registerRejectsInvalidInputWithoutWritingToDatabase() throws Exception {
        MockMvc mvc = refreshMvc(new AuthTokenService("unit-test-only-secret"));

        // 1. Missing/blank name
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "   ",
                            "email": "valid@example.com",
                            "telefono": "999000444",
                            "rol": "jugador",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El nombre es obligatorio"));

        // 2. Missing/blank email
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Valid Name",
                            "email": "   ",
                            "telefono": "999000444",
                            "rol": "jugador",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El correo electrónico es obligatorio"));

        // 3. Malformed email
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Valid Name",
                            "email": "not-an-email",
                            "telefono": "999000444",
                            "rol": "jugador",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("El correo electrónico no es válido"));

        // 4. Short password (< 8 chars)
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Valid Name",
                            "email": "shortpass@example.com",
                            "telefono": "999000444",
                            "rol": "jugador",
                            "password": "123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("La contraseña debe contener al menos 8 caracteres"));

        // 5. Password > 72 bytes
        String tooLongPass = "a".repeat(73);
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Valid Name",
                            "email": "longpass@example.com",
                            "telefono": "999000444",
                            "rol": "jugador",
                            "password": "%s",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """.formatted(tooLongPass)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("La contraseña no debe exceder 72 bytes"));

        // 6. Duplicate email
        mvc.perform(post("/api/auth/register").contentType("application/json")
                .content("""
                        {
                            "nombre": "Duplicate Test",
                            "email": "dueno@canchero.pe",
                            "telefono": "999000444",
                            "rol": "jugador",
                            "password": "valid-password-123",
                            "termsAccepted": true,
                            "privacyNoticeAcknowledged": true,
                            "termsVersion": "2026-11-17",
                            "privacyVersion": "2026-11-17"
                        }
                        """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("El email ya está registrado"));

        // Verify no stray users were written
        Integer count = jdbc.queryForObject("select count(*) from usuario where lower(correo) in ('valid@example.com', 'shortpass@example.com', 'longpass@example.com')", Integer.class);
        assertEquals(0, count, "No invalid user must be written to the database");
    }

    @Test
    void loginAndSessionAuthenticationRemainFunctionalWithoutRegression() throws Exception {
        MockMvc mvc = refreshMvc(new AuthTokenService("unit-test-only-secret"));

        // Existing owner login
        String loginBody = mvc.perform(post("/api/auth/login").contentType("application/json")
                .content("""
                        {
                            "email": "dueno@canchero.pe",
                            "password": "unit-test-only-password"
                        }
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("dueno@canchero.pe"))
                .andExpect(jsonPath("$.user.rol").value("admin"))
                .andReturn().getResponse().getContentAsString();

        String token = new ObjectMapper().readTree(loginBody).get("token").asText();
        assertNotNull(token);

        // Access /api/auth/me with the issued token
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("dueno@canchero.pe"));
    }
}
