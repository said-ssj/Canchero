package pe.canchero.backend.service;

import java.util.UUID;
import java.util.List;
import java.sql.Time;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.CourtDto;
import pe.canchero.backend.web.dto.CourtRequest;
import pe.canchero.backend.web.dto.QuoteRequest;
import pe.canchero.backend.web.dto.QuoteResponse;
import static org.junit.jupiter.api.Assertions.*;

class CourtTariffsTest {
    @Test
    void persistsBothDailyRatesWithoutFlatteningTheNightPrice() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("""
                create table tarifa_cancha (id_cancha int, dia_semana int, hora_inicio time,
                hora_fin time, precio decimal(10,2), estado char(1), usucre varchar(100),
                pccre varchar(100), fecmod timestamp, usmod varchar(100))
                """);
        var request = new CourtRequest("54", "Cancha", "Futbol 7", "Grass", null, List.of(), true, true, 50, 60.0, "18:00");
        ReflectionTestUtils.invokeMethod(new VenueService(jdbc), "syncTarifas", 701, request);
        assertEquals(14, jdbc.queryForObject("select count(*) from tarifa_cancha where estado = 'A'", Integer.class));
        assertEquals(7, jdbc.queryForObject("select count(*) from tarifa_cancha where precio = 50 and hora_fin = ?", Integer.class, Time.valueOf("18:00:00")));
        assertEquals(7, jdbc.queryForObject("select count(*) from tarifa_cancha where precio = 60 and hora_inicio = ?", Integer.class, Time.valueOf("18:00:00")));
    }

    @Test
    void roundTripsArbitraryNightStartHoursAndPreservesDayAndNightPrices() {
        var jdbc = setupCourtTariffJdbc();
        var service = new VenueService(jdbc);

        var earlyNight = new CourtRequest("10", "Cancha 1", "Fútbol 7", "Grass Sintético", null, List.of(), true, true, 80, 120.0, "16:00");
        ReflectionTestUtils.invokeMethod(service, "syncTarifas", 101, earlyNight);

        CourtDto fetchedEarly = service.getCourt("101").orElseThrow();
        assertEquals("16:00", fetchedEarly.horaInicioNoche());
        assertEquals(80.0, fetchedEarly.precioHora());
        assertEquals(120.0, fetchedEarly.precioHoraNoche());

        QuoteResponse earlyQuote = service.quoteCourtBooking("101", new QuoteRequest("2026-10-22", List.of(15, 16)));
        assertTrue(earlyQuote.valid());
        assertEquals(80.0, earlyQuote.tranches().get(0).price());
        assertFalse(earlyQuote.tranches().get(0).isNight());
        assertEquals(120.0, earlyQuote.tranches().get(1).price());
        assertTrue(earlyQuote.tranches().get(1).isNight());
        assertEquals(200.0, earlyQuote.subtotal());

        var lateNightLowerPrice = new CourtRequest("10", "Cancha 1", "Fútbol 7", "Grass Sintético", null, List.of(), true, true, 120, 95.0, "20:00");
        ReflectionTestUtils.invokeMethod(service, "syncTarifas", 101, lateNightLowerPrice);

        CourtDto fetchedLate = service.getCourt("101").orElseThrow();
        assertEquals("20:00", fetchedLate.horaInicioNoche());
        assertEquals(120.0, fetchedLate.precioHora());
        assertEquals(95.0, fetchedLate.precioHoraNoche());
    }

    @Test
    void singleFlatTariffDefaultsNightHourTo18AndRejectsInvalidNightStarts() {
        var jdbc = setupCourtTariffJdbc();
        jdbc.update("""
                insert into tarifa_cancha (id_cancha, dia_semana, hora_inicio, hora_fin, precio, estado)
                values (101, 4, '08:00:00', '23:00:00', 85.00, 'A')
                """);
        var service = new VenueService(jdbc);

        CourtDto flat = service.getCourt("101").orElseThrow();
        assertEquals(85.0, flat.precioHora());
        assertEquals(85.0, flat.precioHoraNoche());
        assertEquals("18:00", flat.horaInicioNoche());

        for (String invalid : List.of("08:00", "23:00", "invalid")) {
            var badReq = new CourtRequest("10", "Cancha 1", "Fútbol 7", "Grass Sintético", null, List.of(), true, true, 80, 100.0, invalid);
            var ex = assertThrows(ResponseStatusException.class,
                    () -> ReflectionTestUtils.invokeMethod(service, "syncTarifas", 101, badReq));
            assertEquals(400, ex.getStatusCode().value());
        }
    }

    private static JdbcTemplate setupCourtTariffJdbc() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("create table tipo_cancha (id_tipo_cancha int primary key, nombre varchar(50), estado char(1))");
        jdbc.execute("""
                create table cancha (
                    id_cancha int primary key,
                    id_sede int,
                    id_tipo_cancha int,
                    nombre_numero varchar(100),
                    techada boolean,
                    foto_url varchar(255),
                    superficie varchar(80),
                    estado char(1),
                    equipamiento varchar array
                )
                """);
        jdbc.execute("""
                create table tarifa_cancha (
                    id_tarifa int generated by default as identity primary key,
                    id_cancha int,
                    dia_semana int,
                    hora_inicio time,
                    hora_fin time,
                    precio decimal(10,2),
                    estado char(1),
                    usucre varchar(100),
                    pccre varchar(100),
                    fecmod timestamp,
                    usmod varchar(100)
                )
                """);
        jdbc.update("insert into tipo_cancha values (1, 'Fútbol 7', 'A')");
        jdbc.update("insert into cancha values (101, 10, 1, 'Cancha 1', true, null, 'Grass Sintético', 'A', null)");
        return jdbc;
    }
}
