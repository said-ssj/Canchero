package pe.canchero.backend.service;

import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pe.canchero.backend.it.PostgresTestServer;
import static org.junit.jupiter.api.Assertions.*;

/** Alta simulada exclusivamente en PostgreSQL desechable; nunca registra cuentas remotas. */
class SignupTriggerPostgresTest {
    JdbcTemplate jdbc;
    @BeforeEach void setup() throws Exception {
        PostgresTestServer.requireAvailable();
        try(var connection=PostgresTestServer.dataSource().getConnection()) {
            String url=connection.getMetaData().getURL();
            assertTrue(url.contains("localhost") || url.contains("127.0.0.1"));
        }
        jdbc=new JdbcTemplate(PostgresTestServer.dataSource());
        jdbc.execute("""
            drop schema if exists auth cascade; drop schema public cascade;
            create schema public; create schema auth;
            DO $$ BEGIN
              IF NOT EXISTS(select 1 from pg_roles where rolname='anon') THEN CREATE ROLE anon; END IF;
              IF NOT EXISTS(select 1 from pg_roles where rolname='authenticated') THEN CREATE ROLE authenticated; END IF;
            END $$;
            create table auth.users(id uuid primary key,email text,raw_user_meta_data jsonb,raw_app_meta_data jsonb);
            create table public.rol(id_rol int primary key,nombre text,estado text);
            insert into public.rol values(1,'dueno','A'),(2,'superadmin','A'),(3,'cliente','A');
            create table public.usuario(id_usuario uuid primary key,id_rol int,nombre text,apellido text,correo text,password_hash text,
                telefono text,usucre text,pccre text,feccre timestamptz,estado text);
            create table public.cliente(id_cliente uuid primary key,id_usuario uuid,tipo_documento text,numero_documento text,
                nombres text,apellidos text,telefono text,correo text,usucre text,pccre text,feccre timestamptz,estado text);
            create table public.usuario_auth_google(id_auth uuid primary key,id_usuario uuid);
            create table public.perfil_jugador(id_usuario uuid primary key,foto text);
            """);
        Path root=Path.of("../..");
        jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261128161846_alta_publica_sin_roles_elevados.sql")));
        jdbc.execute("create trigger on_auth_user_created after insert on auth.users for each row execute function public.handle_new_user()");
    }
    UUID signup(String email,String provider,String metadata) {
        UUID id=UUID.randomUUID();
        jdbc.update("insert into auth.users values(?,?,?::jsonb,jsonb_build_object('provider',?::text))",id,email,metadata,provider);
        return id;
    }
    @Test void editableMetadataNeverGrantsOwnerOrAdministrator() {
        UUID id=signup("new@example.test","email","{\"nombre\":\"Prueba Alta\",\"rol\":\"dueno\",\"role\":\"superadmin\",\"id_rol\":2}");
        assertEquals(3,jdbc.queryForObject("select id_rol from public.usuario where id_usuario=?",Integer.class,id));
        assertEquals(0,jdbc.queryForObject("select count(*) from public.usuario_auth_google",Integer.class));
    }
    @Test void missingPlayerRoleDoesNotFallBackToPrivilegedNumericId() {
        jdbc.update("delete from public.rol where id_rol=3");
        assertThrows(org.springframework.dao.DataAccessException.class,()->signup("blocked@example.test","email","{}"));
        assertEquals(0,jdbc.queryForObject("select count(*) from public.usuario",Integer.class));
        assertEquals(0,jdbc.queryForObject("select count(*) from auth.users",Integer.class));
    }
    @Test void existingEmailRequiresApplicationSideConfirmationBeforeLinking() {
        UUID existing=UUID.randomUUID();
        jdbc.update("insert into public.usuario(id_usuario,id_rol,correo,estado) values(?,1,'existing@example.test','A')",existing);
        signup("existing@example.test","google","{\"rol\":\"dueno\"}");
        assertEquals(0,jdbc.queryForObject("select count(*) from public.usuario_auth_google",Integer.class));
        assertEquals(1,jdbc.queryForObject("select count(*) from public.usuario",Integer.class));
    }
    @Test void newGoogleAccountLinksOnlyItsOwnPlayerIdentity() {
        UUID id=signup("google@example.test","google","{\"nombre\":\"Jugador Google\"}");
        assertEquals(id,jdbc.queryForObject("select id_usuario from public.usuario_auth_google where id_auth=?",UUID.class,id));
        assertEquals(3,jdbc.queryForObject("select id_rol from public.usuario where id_usuario=?",Integer.class,id));
    }
}
