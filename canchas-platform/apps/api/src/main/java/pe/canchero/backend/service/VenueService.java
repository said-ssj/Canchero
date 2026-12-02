package pe.canchero.backend.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import pe.canchero.backend.service.alerts.VenueAlertService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.CourtAvailabilityResponse;
import pe.canchero.backend.web.dto.CourtDto;
import pe.canchero.backend.web.dto.CourtRequest;
import pe.canchero.backend.web.dto.QuoteRequest;
import pe.canchero.backend.web.dto.QuoteResponse;
import pe.canchero.backend.web.dto.PublicSocialProofResponse;
import pe.canchero.backend.web.dto.VenueRequest;
import pe.canchero.backend.web.dto.VenueResponse;
import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Time;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Sedes y canchas: catálogo, alta/edición, tarifas, disponibilidad y cotización. */
@Service
public class VenueService extends JdbcSupport {

    private final boolean hasVerificationColumn;
    private final boolean hasResenaTable;
    private final boolean hasResenaSinteticaColumn;
    private final boolean hasAvailabilityTables;
    private final Clock clock;
    private final VenueAlertService alerts;
    private boolean localCatalogPreview;

    @Autowired
    void configureLocalPreview(Environment environment) {
        localCatalogPreview = LocalPresentationPolicy.catalogEnabled(environment);
    }

    private String publicVerificationFilter() {
        if (!hasVerificationColumn) {
            return " ";
        }
        return " and s.estado_verificacion != 'SUSPENDIDA' ";
    }

    public VenueService(JdbcTemplate jdbc) {
        this(jdbc, Clock.system(LIMA_ZONE), null);
    }

    @Autowired
    public VenueService(JdbcTemplate jdbc, ObjectProvider<VenueAlertService> alertsProvider) {
        this(jdbc, Clock.system(LIMA_ZONE), alertsProvider == null ? null : alertsProvider.getIfAvailable());
    }

    VenueService(JdbcTemplate jdbc, Clock clock) {
        this(jdbc, clock, null);
    }

    VenueService(JdbcTemplate jdbc, Clock clock, VenueAlertService alerts) {
        super(jdbc);
        this.clock = clock == null ? Clock.system(LIMA_ZONE) : clock;
        this.alerts = alerts;
        this.hasVerificationColumn = detectQuery(jdbc, "select estado_verificacion from sede where 1 = 0");
        this.hasResenaTable = detectQuery(jdbc, "select id_sede, puntuacion, estado from resena where 1 = 0");
        this.hasResenaSinteticaColumn =
                this.hasResenaTable && detectQuery(jdbc, "select es_sintetica from resena where 1 = 0");
        this.hasAvailabilityTables =
                detectQuery(jdbc, "select id_sede, dia_semana, apertura, cierre, estado from tipo_horario where 1 = 0")
                        && detectQuery(jdbc, "select id_cancha, id_estado_reserva, fecha_reserva, hora_inicio, hora_fin, estado from reserva where 1 = 0")
                        && detectQuery(jdbc, "select id_estado_reserva, nombre, estado from estado_reserva where 1 = 0")
                        && detectQuery(jdbc, "select id_cancha, fecha_inicio, fecha_fin, estado from bloqueo_mantenimiento where 1 = 0");
    }

    private static boolean detectQuery(JdbcTemplate jdbc, String probeSql) {
        try {
            jdbc.queryForList(probeSql);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    public List<VenueResponse> listVenues(String ciudad, String distrito, String deporte) {
        return listVenues(ciudad, distrito, deporte, null, null);
    }

    public List<VenueResponse> listVenues(
            String ciudad, String distrito, String deporte, String fecha, String hora) {
        LocalDate parsedDate = parseOptionalDate(fecha);
        Integer parsedHour = parseOptionalHour(hora);
        LocalDate today = LocalDate.now(clock);
        LocalDate targetDate = parsedDate != null ? parsedDate : (parsedHour != null ? today : null);

        String resenaJoin = hasResenaTable
                ? """
                 left join (
                     select id_sede,
                            count(*)::int as resenas_count,
                            round(avg(puntuacion)::numeric, 1)::double precision as real_rating
                     from resena
                     where estado = 'A'"""
                        + (hasResenaSinteticaColumn ? " and not coalesce(es_sintetica, false)" : "")
                        + """
                     group by id_sede
                 ) rev on rev.id_sede = s.id_sede
                """
                : "";
        String ratingSelect = hasResenaTable
                ? "case when coalesce(rev.resenas_count, 0) > 0 then rev.real_rating else null end as rating, coalesce(rev.resenas_count, 0) as resenas_count"
                : "s.rating as rating, 0 as resenas_count";
        String ratingGroup = hasResenaTable ? ", rev.resenas_count, rev.real_rating" : "";

        String sql = """
                select s.id_sede, s.nombre, s.direccion, s.telefono, s.descripcion, s.imagen_url,
                       s.id_dueno, s.latitud, s.longitud, s.id_distrito,
                       d.nombre as distrito_nombre, p.nombre as ciudad_nombre,
                       coalesce(min(t.precio), 80) as tarifa_base, """
                + ratingSelect
                + (hasVerificationColumn ? ", s.estado_verificacion " : " ")
                + """
                from sede s
                left join distrito d on d.id_distrito = s.id_distrito
                left join provincia p on p.id_provincia = d.id_provincia
                left join cancha c on c.id_sede = s.id_sede and c.estado = 'A'
                left join tarifa_cancha t on t.id_cancha = c.id_cancha and t.estado = 'A'
                """
                + resenaJoin
                + "where s.estado = 'A'"
                + publicVerificationFilter()
                + "group by s.id_sede, d.nombre, p.nombre"
                + ratingGroup
                + (hasVerificationColumn ? ", s.estado_verificacion" : "")
                + " order by rating desc nulls last, s.nombre";

        var venues = jdbc.query(sql, venueRowMapper()).stream()
                .filter(v -> matchesLocation(v, ciudad, distrito))
                .toList();
        if (venues.isEmpty()) return venues;

        var courtsByVenue = jdbc.query(courtsSql(" where c.estado = 'A' ") + " order by c.nombre_numero", courtRowMapper())
                .stream().collect(java.util.stream.Collectors.groupingBy(CourtDto::venueId));

        List<VenueResponse> hydrated = venues.stream()
                .map(v -> withCourts(v, courtsByVenue.getOrDefault(Integer.parseInt(v.id()), List.of())))
                .filter(v -> matchesSport(v, deporte))
                .toList();
        if (hydrated.isEmpty() || !hasAvailabilityTables) {
            return hydrated;
        }
        return enrichAndFilterAvailability(hydrated, today, targetDate, parsedHour);
    }

    public List<VenueResponse> listFeaturedVenues(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 12));
        return listVenues(null, null, null, null, null).stream()
                .filter(v -> (hasVerificationColumn && v.verificada()) && !v.canchas().isEmpty())
                .sorted(Comparator.comparingDouble(VenueService::featuredScore).reversed()
                        .thenComparing(Comparator.comparingInt(VenueResponse::resenasCount).reversed())
                        .thenComparing(Comparator.comparingInt(VenueResponse::horariosLibresHoy).reversed())
                        .thenComparing(VenueResponse::nombre, String.CASE_INSENSITIVE_ORDER))
                .limit(safeLimit)
                .toList();
    }

    public PublicSocialProofResponse getPublicSocialProof() {
        String verifiedFilter = hasVerificationColumn ? " and s.estado_verificacion = 'VERIFICADA'" : " and false";
        int verifiedVenues = safeCount("select count(*)::int from sede s where s.estado = 'A'" + verifiedFilter);
        int verifiedCourts = safeCount("""
                select count(*)::int
                from cancha c
                join sede s on s.id_sede = c.id_sede
                where c.estado = 'A' and s.estado = 'A'""" + verifiedFilter);

        boolean hasLocationTables = detectQuery(jdbc,
                "select s.id_distrito, d.id_provincia, p.nombre from sede s join distrito d on d.id_distrito = s.id_distrito join provincia p on p.id_provincia = d.id_provincia where 1 = 0");
        int verifiedVenuesLima = hasLocationTables
                ? safeCount("""
                        select count(*)::int
                        from sede s
                        left join distrito d on d.id_distrito = s.id_distrito
                        left join provincia p on p.id_provincia = d.id_provincia
                        where s.estado = 'A'""" + verifiedFilter
                        + " and lower(coalesce(p.nombre, '')) like '%lima%'")
                : 0;
        int verifiedCourtsLima = hasLocationTables
                ? safeCount("""
                        select count(*)::int
                        from cancha c
                        join sede s on s.id_sede = c.id_sede
                        left join distrito d on d.id_distrito = s.id_distrito
                        left join provincia p on p.id_provincia = d.id_provincia
                        where c.estado = 'A' and s.estado = 'A'""" + verifiedFilter
                        + " and lower(coalesce(p.nombre, '')) like '%lima%'")
                : 0;

        int completedBookings = safeCount("""
                select count(*)::int
                from reserva r
                join estado_reserva er on er.id_estado_reserva = r.id_estado_reserva
                where r.estado = 'A' and lower(trim(er.nombre)) = 'completada'""");

        int registeredPlayers = safeCount("""
                select count(*)::int
                from usuario u
                join rol ro on ro.id_rol = u.id_rol
                where u.estado = 'A' and lower(trim(ro.nombre)) in ('cliente', 'jugador')""");

        int verifiedReviews = hasResenaTable
                ? safeCount("select count(*)::int from resena res where res.estado = 'A' and res.id_reserva is not null"
                        + (hasResenaSinteticaColumn ? " and not coalesce(res.es_sintetica, false)" : ""))
                : 0;

        String stage = (completedBookings >= 50 && verifiedVenues >= 10 && registeredPlayers >= 50)
                ? "growth"
                : "early";

        // No se inventan testimonios; solo se mostrarán cuando existan registros reales con permiso expreso.
        return new PublicSocialProofResponse(
                stage,
                verifiedVenues,
                verifiedCourts,
                verifiedVenuesLima,
                verifiedCourtsLima,
                completedBookings,
                registeredPlayers,
                verifiedReviews,
                List.of());
    }

    private int safeCount(String sql) {
        try {
            Integer val = jdbc.queryForObject(sql, Integer.class);
            return val != null ? Math.max(0, val) : 0;
        } catch (Exception ex) {
            return 0;
        }
    }

    private static double featuredScore(VenueResponse venue) {
        double ratingScore = venue.resenasCount() > 0 && venue.rating() != null && venue.rating() > 0
                ? Math.min(5.0, venue.rating())
                : 0.0;
        double availabilityScore = venue.disponibleHoy()
                ? 2.0 + Math.min(venue.horariosLibresHoy(), 10) * 0.05
                : 0.0;
        return ratingScore + availabilityScore;
    }

    public Optional<VenueResponse> getVenue(String id) {
        String resenaJoin = hasResenaTable
                ? """
                 left join (
                     select id_sede,
                            count(*)::int as resenas_count,
                            round(avg(puntuacion)::numeric, 1)::double precision as real_rating
                     from resena
                     where estado = 'A'"""
                        + (hasResenaSinteticaColumn ? " and not coalesce(es_sintetica, false)" : "")
                        + """
                     group by id_sede
                 ) rev on rev.id_sede = s.id_sede
                """
                : "";
        String ratingSelect = hasResenaTable
                ? "case when coalesce(rev.resenas_count, 0) > 0 then rev.real_rating else null end as rating, coalesce(rev.resenas_count, 0) as resenas_count"
                : "s.rating as rating, 0 as resenas_count";
        String ratingGroup = hasResenaTable ? ", rev.resenas_count, rev.real_rating" : "";

        Optional<VenueResponse> found = jdbc.query("""
                        select s.id_sede, s.nombre, s.direccion, s.telefono, s.descripcion, s.imagen_url,
                               s.id_dueno, s.latitud, s.longitud, s.id_distrito,
                               d.nombre as distrito_nombre, p.nombre as ciudad_nombre,
                               coalesce(min(t.precio), 80) as tarifa_base, """
                        + ratingSelect
                        + (hasVerificationColumn ? ", s.estado_verificacion " : " ")
                        + """
                        from sede s
                        left join distrito d on d.id_distrito = s.id_distrito
                        left join provincia p on p.id_provincia = d.id_provincia
                        left join cancha c on c.id_sede = s.id_sede and c.estado = 'A'
                        left join tarifa_cancha t on t.id_cancha = c.id_cancha and t.estado = 'A'
                        """
                        + resenaJoin
                        + "where s.id_sede = ? and s.estado = 'A'"
                        + publicVerificationFilter()
                        + "group by s.id_sede, d.nombre, p.nombre"
                        + ratingGroup
                        + (hasVerificationColumn ? ", s.estado_verificacion" : ""),
                venueRowMapper(),
                Integer.parseInt(id)
        ).stream().findFirst().map(v -> withCourts(v, true));
        if (found.isEmpty() || !hasAvailabilityTables) {
            return found;
        }
        LocalDate today = LocalDate.now(clock);
        List<VenueResponse> enriched = enrichAndFilterAvailability(List.of(found.get()), today, null, null);
        return enriched.isEmpty() ? found : Optional.of(enriched.get(0));
    }

    public List<java.util.Map<String, Object>> listRoles() {
        return jdbc.queryForList("""
                select id_rol, nombre, descripcion, estado
                from rol
                where estado = 'A'
                order by id_rol
                """);
    }

    public List<java.util.Map<String, Object>> listCourtTypes() {
        return jdbc.queryForList("""
                select id_tipo_cancha, nombre, descripcion, estado
                from tipo_cancha
                where estado = 'A'
                order by id_tipo_cancha
                """);
    }

    public List<java.util.Map<String, Object>> listPaymentMethods() {
        return jdbc.queryForList("""
                select id_metodo_pago, nombre, descripcion, estado
                from metodo_pago
                where estado = 'A'
                order by id_metodo_pago
                """);
    }

    public List<java.util.Map<String, Object>> listReservationStatuses() {
        return jdbc.queryForList("""
                select id_estado_reserva, nombre, color_hex, estado
                from estado_reserva
                where estado = 'A'
                order by id_estado_reserva
                """);
    }

    public List<java.util.Map<String, Object>> listDistricts() {
        return jdbc.queryForList("""
                select d.id_distrito, d.nombre as distrito, p.id_provincia, p.nombre as provincia,
                       dep.id_departamento, dep.nombre as departamento
                from distrito d
                join provincia p on p.id_provincia = d.id_provincia
                join departamento dep on dep.id_departamento = p.id_departamento
                where d.estado = 'A' and p.estado = 'A' and dep.estado = 'A'
                order by dep.nombre, p.nombre, d.nombre
                """);
    }

    public VenueResponse createVenue(VenueRequest request, UUID ownerId) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    insert into sede (id_dueno, id_distrito, nombre, direccion, telefono, descripcion, imagen_url,
                                      latitud, longitud, rating, estado, usucre, pccre)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'A', 'API', 'SPRING')
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setObject(1, ownerId);
            ps.setInt(2, 1);
            ps.setString(3, fallback(request.nombre(), "Mi Sede Deportiva"));
            ps.setString(4, fallback(request.direccion(), "Sin direccion registrada"));
            ps.setString(5, request.telefono());
            ps.setString(6, request.descripcion());
            ps.setString(7, request.portadaUrl());
            ps.setObject(8, request.latitud());
            ps.setObject(9, request.longitud());
            ps.setBigDecimal(10, BigDecimal.valueOf(4.5));
            return ps;
        }, keyHolder);
        Number id = (Number) keyHolder.getKeys().get("id_sede");
        return getVenue(String.valueOf(id)).orElseThrow();
    }

    public Optional<VenueResponse> updateVenue(String id, VenueRequest request) {
        int updated = jdbc.update("""
                update sede
                set nombre = ?, direccion = ?, telefono = ?, descripcion = ?, imagen_url = ?,
                    latitud = ?, longitud = ?, fecmod = now(), usmod = 'API', pcmod = 'SPRING'
                where id_sede = ?
                """,
                fallback(request.nombre(), "Mi Sede Deportiva"),
                fallback(request.direccion(), "Sin direccion registrada"),
                request.telefono(),
                request.descripcion(),
                request.portadaUrl(),
                request.latitud(),
                request.longitud(),
                Integer.parseInt(id));
        return updated == 0 ? Optional.empty() : getVenue(id);
    }

    /** Solo para el admin: pasa la sede a la cuenta de dueño con ese correo. */
    public Optional<VenueResponse> assignOwner(int venueId, String email) {
        String correo = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (correo.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica el correo del nuevo dueño");
        var cuentas = jdbc.query("""
                select u.id_usuario, r.nombre as rol from usuario u join rol r on r.id_rol = u.id_rol
                where lower(u.correo) = ? and u.estado = 'A' and r.estado = 'A'
                """, (rs, rowNum) -> Map.entry(rs.getObject("id_usuario", UUID.class), rs.getString("rol")), correo);
        if (cuentas.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No hay una cuenta activa con ese correo");
        if (!Roles.isOwner(cuentas.get(0).getValue())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Esa cuenta no tiene rol de dueño");
        }
        int updated = jdbc.update("""
                update sede set id_dueno = ?, fecmod = now(), usmod = 'API', pcmod = 'SPRING'
                where id_sede = ? and estado = 'A'
                """, cuentas.get(0).getKey(), venueId);
        return updated == 0 ? Optional.empty() : getVenue(String.valueOf(venueId));
    }

    /** Solo superadmin: da o retira el visto bueno manual a una sede (la muestra en "Sedes destacadas"). */
    public Optional<VenueResponse> setVerification(int venueId, boolean verified) {
        if (!hasVerificationColumn) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "La base de datos no tiene la columna estado_verificacion");
        }
        int updated = jdbc.update("""
                update sede set estado_verificacion = ?, verificada_en = case when ? then now() else null end,
                       fecmod = now(), usmod = 'SUPERADMIN', pcmod = 'SPRING'
                where id_sede = ? and estado = 'A'
                """, verified ? "VERIFICADA" : "BORRADOR", verified, venueId);
        return updated == 0 ? Optional.empty() : getVenue(String.valueOf(venueId));
    }

    public boolean deleteVenue(String id) {
        return jdbc.update("""
                update sede set estado = 'I', fecmod = now(), usmod = 'API', pcmod = 'SPRING'
                where id_sede = ?
                """, Integer.parseInt(id)) > 0;
    }

    public List<CourtDto> listCourts(String venueId) {
        if (venueId != null && !venueId.isBlank()) {
            return jdbc.query(courtsSql(" where c.id_sede = ? ") + " order by c.nombre_numero", courtRowMapper(), Integer.parseInt(venueId));
        }
        return jdbc.query(courtsSql("") + " order by c.nombre_numero", courtRowMapper());
    }

    public List<CourtDto> listCourtsForVenues(List<Integer> venueIds) {
        if (venueIds == null || venueIds.isEmpty()) return List.of();
        String inClause = venueIds.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
        return jdbc.query(courtsSql(" where c.id_sede in (" + inClause + ") ") + " order by c.nombre_numero", courtRowMapper());
    }

    public Optional<CourtDto> getCourt(String id) {
        return jdbc.query(courtsSql(" where c.id_cancha = ? "), courtRowMapper(), Integer.parseInt(id)).stream().findFirst();
    }

    public CourtAvailabilityResponse getCourtAvailability(String courtIdRaw, String fromRaw, String toRaw) {
        int courtId;
        try {
            courtId = Integer.parseInt(courtIdRaw);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "courtId inválido");
        }
        LocalDate fromDate = parseDate(fromRaw);
        LocalDate toDate = parseDate(toRaw);
        if (toDate.isBefore(fromDate)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El rango de fechas es inválido");
        }

        List<Integer> sedeIds = jdbc.queryForList(
                "select id_sede from cancha where id_cancha = ? and estado = 'A'",
                Integer.class,
                courtId);
        if (sedeIds.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Cancha no encontrada o inactiva");
        }
        int sedeId = sedeIds.get(0);

        List<CourtAvailabilityResponse.ScheduleWindowDto> horarios = jdbc.query("""
                select id_sede, dia_semana, apertura, cierre, estado
                from tipo_horario
                where id_sede = ?
                order by dia_semana, id_tipo_horario
                """,
                (rs, rowNum) -> new CourtAvailabilityResponse.ScheduleWindowDto(
                        rs.getInt("id_sede"),
                        rs.getInt("dia_semana"),
                        formatTime(rs.getTime("apertura")),
                        formatTime(rs.getTime("cierre")),
                        rs.getString("estado")),
                sedeId);

        List<CourtAvailabilityResponse.TariffRuleDto> tarifas = jdbc.query("""
                select id_cancha, dia_semana, hora_inicio, hora_fin, precio, estado
                from tarifa_cancha
                where id_cancha = ? and estado = 'A'
                order by dia_semana, hora_inicio
                """,
                (rs, rowNum) -> new CourtAvailabilityResponse.TariffRuleDto(
                        rs.getInt("id_cancha"),
                        rs.getInt("dia_semana"),
                        formatTime(rs.getTime("hora_inicio")),
                        formatTime(rs.getTime("hora_fin")),
                        rs.getBigDecimal("precio") == null ? 80 : rs.getBigDecimal("precio").doubleValue(),
                        rs.getString("estado")),
                courtId);

        LocalDateTime rangeStart = fromDate.atStartOfDay();
        LocalDateTime rangeEnd = toDate.plusDays(1).atStartOfDay();
        List<CourtAvailabilityResponse.MaintenanceBlockDto> bloqueos = jdbc.query("""
                select id_bloqueo, id_cancha, motivo, fecha_inicio, fecha_fin, estado
                from bloqueo_mantenimiento
                where id_cancha = ?
                  and estado = 'A'
                  and fecha_inicio < ?
                  and fecha_fin > ?
                order by fecha_inicio
                """,
                (rs, rowNum) -> {
                    LocalDateTime fi = toLocalDateTime(rs, "fecha_inicio");
                    LocalDateTime ff = toLocalDateTime(rs, "fecha_fin");
                    return new CourtAvailabilityResponse.MaintenanceBlockDto(
                            rs.getInt("id_bloqueo"),
                            rs.getInt("id_cancha"),
                            rs.getString("motivo"),
                            fi == null ? "" : fi.toString(),
                            ff == null ? "" : ff.toString(),
                            rs.getString("estado"));
                },
                courtId,
                rangeEnd,
                rangeStart);

        List<CourtAvailabilityResponse.OccupiedIntervalDto> ocupaciones = jdbc.query("""
                select r.id_cancha, r.fecha_reserva, r.hora_inicio, r.hora_fin, coalesce(er.nombre, 'confirmada') as estado_nombre
                from reserva r
                join estado_reserva er on er.id_estado_reserva = r.id_estado_reserva
                where r.id_cancha = ?
                  and r.fecha_reserva between ? and ?
                  and r.estado = 'A'
                  and er.estado = 'A'
                  and (lower(er.nombre) like '%pend%' or lower(er.nombre) like '%confirm%' or lower(er.nombre) like '%aprob%' or lower(er.nombre) like '%complet%' or lower(er.nombre) like '%final%' or lower(er.nombre) like '%jug%')
                order by r.fecha_reserva, r.hora_inicio
                """,
                (rs, rowNum) -> new CourtAvailabilityResponse.OccupiedIntervalDto(
                        rs.getInt("id_cancha"),
                        rs.getObject("fecha_reserva", LocalDate.class).toString(),
                        formatTime(rs.getTime("hora_inicio")),
                        formatTime(rs.getTime("hora_fin")),
                        rs.getString("estado_nombre").toLowerCase(Locale.ROOT)),
                courtId,
                fromDate,
                toDate);

        return new CourtAvailabilityResponse(
                String.valueOf(courtId),
                String.valueOf(sedeId),
                fromDate.toString(),
                toDate.toString(),
                horarios,
                tarifas,
                bloqueos,
                ocupaciones);
    }

    public QuoteResponse quoteCourtBooking(String courtIdRaw, QuoteRequest request) {
        int courtId;
        try {
            courtId = Integer.parseInt(courtIdRaw);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "courtId inválido");
        }
        CourtDto court = getCourt(String.valueOf(courtId))
                .filter(CourtDto::disponible)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cancha no encontrada o inactiva"));

        if (request == null || request.hours() == null || request.hours().isEmpty()) {
            return new QuoteResponse(false, "Selecciona al menos un turno disponible.", String.valueOf(courtId),
                    request == null ? null : request.fecha(), null, null, null, 0, List.of(), 0, 0);
        }

        LocalDate fecha = parseDate(request.fecha());
        List<Integer> sorted = request.hours().stream().distinct().sorted().toList();
        if (sorted.size() != request.hours().size()) {
            return new QuoteResponse(false, "Existen turnos duplicados en la selección.", String.valueOf(courtId),
                    fecha.toString(), null, null, null, sorted.size(), List.of(), 0, 0);
        }
        for (int h : sorted) {
            if (h < 0 || h > 23) {
                return new QuoteResponse(false, "Hora fuera de rango permitido (0..23).", String.valueOf(courtId),
                        fecha.toString(), null, null, null, sorted.size(), List.of(), 0, 0);
            }
        }
        for (int i = 0; i < sorted.size() - 1; i++) {
            if (sorted.get(i + 1) != sorted.get(i) + 1) {
                String gapStart = String.format("%02d:00", sorted.get(i) + 1);
                String gapEnd = String.format("%02d:00", sorted.get(i + 1));
                return new QuoteResponse(
                        false,
                        "Existe un hueco no seleccionado entre las " + gapStart + " y las " + gapEnd + ". Los turnos deben ser horas continuas en la misma cancha.",
                        String.valueOf(courtId),
                        fecha.toString(),
                        null,
                        null,
                        null,
                        sorted.size(),
                        List.of(),
                        0,
                        0);
            }
        }

        int dayOfWeek = fecha.getDayOfWeek().getValue() % 7; // 0 = domingo .. 6 = sábado
        int legacyIsoDay = fecha.getDayOfWeek().getValue(); // 1 = lunes .. 7 = domingo
        List<CourtAvailabilityResponse.TariffRuleDto> tarifas = jdbc.query("""
                select id_cancha, dia_semana, hora_inicio, hora_fin, precio, estado
                from tarifa_cancha
                where id_cancha = ? and estado = 'A' and (dia_semana = ? or dia_semana = ?)
                order by hora_inicio
                """,
                (rs, rowNum) -> new CourtAvailabilityResponse.TariffRuleDto(
                        rs.getInt("id_cancha"),
                        rs.getInt("dia_semana"),
                        formatTime(rs.getTime("hora_inicio")),
                        formatTime(rs.getTime("hora_fin")),
                        rs.getBigDecimal("precio") == null ? 80 : rs.getBigDecimal("precio").doubleValue(),
                        rs.getString("estado")),
                courtId,
                dayOfWeek,
                dayOfWeek == 0 ? 7 : legacyIsoDay);

        String nightStartStr = court.horaInicioNoche() == null || court.horaInicioNoche().isBlank() ? "18:00" : court.horaInicioNoche();
        int nightStartHour = Integer.parseInt(nightStartStr.split(":")[0]);
        double dayPrice = court.precioHora();
        double nightPrice = court.precioHoraNoche() != null ? court.precioHoraNoche() : dayPrice;

        List<QuoteResponse.QuoteTrancheDto> tranches = new ArrayList<>();
        double subtotal = 0;
        for (int hour : sorted) {
            String tStart = String.format("%02d:00", hour);
            String tEnd = hour + 1 == 24 ? "00:00" : String.format("%02d:00", hour + 1);
            String compareEnd = hour + 1 == 24 ? "24:00" : tEnd;
            boolean isNight = hour >= nightStartHour;

            Double matchedRulePrice = null;
            for (var rule : tarifas) {
                String rStart = rule.horaInicio();
                String rEnd = "00:00".equals(rule.horaFin()) ? "24:00" : rule.horaFin();
                boolean isFullDayFlat = "08:00".equals(rStart) && ("23:00".equals(rEnd) || "24:00".equals(rEnd)) && dayPrice != nightPrice;
                if (!isFullDayFlat && rStart.compareTo(tStart) <= 0 && rEnd.compareTo(compareEnd) >= 0) {
                    matchedRulePrice = rule.precio();
                    break;
                }
            }
            double slotPrice = matchedRulePrice != null ? matchedRulePrice : (isNight ? nightPrice : dayPrice);
            subtotal = round2(subtotal + slotPrice);
            tranches.add(new QuoteResponse.QuoteTrancheDto(
                    hour,
                    tStart,
                    tEnd,
                    tStart + " - " + tEnd,
                    slotPrice,
                    isNight,
                    isNight ? "Noche" : "Día"));
        }

        int startHour = sorted.get(0);
        int endHour = sorted.get(sorted.size() - 1) + 1;
        String timeStart = String.format("%02d:00", startHour);
        String timeEnd = endHour == 24 ? "00:00" : String.format("%02d:00", endHour);
        String displayRange = timeStart + " - " + timeEnd;

        return new QuoteResponse(
                true,
                null,
                String.valueOf(courtId),
                fecha.toString(),
                timeStart,
                timeEnd,
                displayRange,
                sorted.size(),
                tranches,
                subtotal,
                subtotal);
    }

    @Transactional
    public CourtDto createCourt(CourtRequest request) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        int typeId = courtTypeId(request.tipo());
        jdbc.update(connection -> {
            PreparedStatement ps = connection.prepareStatement("""
                    insert into cancha (id_sede, id_tipo_cancha, nombre_numero, techada, foto_url, superficie,
                                        equipamiento, estado, usucre, pccre)
                    values (?, ?, ?, ?, ?, ?, ?, 'A', 'API', 'SPRING')
                    """, Statement.RETURN_GENERATED_KEYS);
            ps.setInt(1, Integer.parseInt(request.venueId()));
            ps.setInt(2, typeId);
            ps.setString(3, fallback(request.nombre(), "Cancha"));
            ps.setBoolean(4, request.techada());
            ps.setString(5, request.foto());
            ps.setString(6, request.superficie());
            ps.setArray(7, textArray(connection, request.equipamiento()));
            return ps;
        }, keyHolder);
        Number id = (Number) keyHolder.getKeys().get("id_cancha");
        syncTarifas(id.intValue(), request);
        CourtDto created = getCourt(String.valueOf(id)).orElseThrow();
        if (alerts != null && created.disponible()) {
            alerts.notifyNewCourt(Integer.parseInt(request.venueId()), created.nombre(), created.tipo());
        }
        return created;
    }

    @Transactional
    public Optional<CourtDto> updateCourt(String id, CourtRequest request) {
        int courtId = Integer.parseInt(id);
        var beforeRows = jdbc.queryForList("""
                select c.id_sede, c.estado,
                       (select min(t.precio) from tarifa_cancha t where t.id_cancha = c.id_cancha and t.estado = 'A') as min_precio
                from cancha c
                where c.id_cancha = ?
                """, courtId);
        int updated = jdbc.update(connection -> {
            boolean updateVenue = request.venueId() != null && !request.venueId().isBlank();
            String sql = "update cancha set id_tipo_cancha = ?, nombre_numero = ?, techada = ?, foto_url = ?, superficie = ?,"
                    + " equipamiento = ?, estado = ?" + (updateVenue ? ", id_sede = ?" : "")
                    + ", fecmod = now(), usmod = 'API', pcmod = 'SPRING' where id_cancha = ?";
            PreparedStatement ps = connection.prepareStatement(sql);
            ps.setInt(1, courtTypeId(request.tipo()));
            ps.setString(2, fallback(request.nombre(), "Cancha"));
            ps.setBoolean(3, request.techada());
            ps.setString(4, request.foto());
            ps.setString(5, request.superficie());
            ps.setArray(6, textArray(connection, request.equipamiento()));
            ps.setString(7, request.disponible() ? "A" : "I");
            int paramIdx = 8;
            if (updateVenue) {
                ps.setInt(paramIdx++, Integer.parseInt(request.venueId().trim()));
            }
            ps.setInt(paramIdx, courtId);
            return ps;
        });
        if (updated == 0) return Optional.empty();
        syncTarifas(courtId, request);
        Optional<CourtDto> after = getCourt(id);
        if (alerts != null && !beforeRows.isEmpty() && after.isPresent()) {
            var old = beforeRows.getFirst();
            int sedeId = after.get().venueId();
            String oldEstado = Objects.toString(old.get("estado"), "A");
            if ("A".equalsIgnoreCase(oldEstado) && !after.get().disponible()) {
                alerts.notifyCourtDeactivated(sedeId, after.get().nombre());
            }
            if (old.get("min_precio") instanceof BigDecimal oldMin) {
                double newDay = request.precioHora();
                double newNight = request.precioHoraNoche() == null ? newDay : request.precioHoraNoche();
                BigDecimal newMin = BigDecimal.valueOf(Math.min(newDay, newNight));
                if (newMin.compareTo(oldMin) < 0) {
                    alerts.notifyPricePromotion(sedeId, after.get().nombre(), oldMin, newMin);
                }
            }
        }
        return after;
    }

    public boolean deleteCourt(String id) {
        int courtId = Integer.parseInt(id);
        var beforeRows = jdbc.queryForList("select id_sede, nombre_numero from cancha where id_cancha = ? and estado = 'A'", courtId);
        boolean deleted = jdbc.update("""
                update cancha set estado = 'I', fecmod = now(), usmod = 'API', pcmod = 'SPRING'
                where id_cancha = ?
                """, courtId) > 0;
        if (deleted && alerts != null && !beforeRows.isEmpty()) {
            var row = beforeRows.getFirst();
            alerts.notifyCourtDeactivated(
                    ((Number) row.get("id_sede")).intValue(),
                    Objects.toString(row.get("nombre_numero"), "Cancha"));
        }
        return deleted;
    }

    private VenueResponse withCourts(VenueResponse venue, boolean includeInactive) {
        List<CourtDto> courts = jdbc.query(courtsSql(" where c.id_sede = ? " + (includeInactive ? "" : " and c.estado = 'A' "))
                        + " order by c.nombre_numero",
                courtRowMapper(),
                Integer.parseInt(venue.id()));
        return withCourts(venue, courts);
    }

    private VenueResponse withCourts(VenueResponse venue, List<CourtDto> courts) {
        List<String> amenidades = courts.stream()
                .flatMap(c -> List.of(c.tipo(), c.superficie(), c.cobertura()).stream())
                .filter(v -> v != null && !v.isBlank())
                .distinct()
                .toList();
        return new VenueResponse(
                venue.id(), venue.ownerId(), venue.nombre(), venue.direccion(), venue.distrito(), venue.ciudad(),
                venue.descripcion(), venue.portadaUrl(), venue.latitud(), venue.longitud(), venue.rating(),
                venue.telefono(), venue.tarifaBase(), venue.fotos(), amenidades, courts,
                venue.estadoVerificacion(), venue.verificada(),
                venue.resenasCount(), venue.disponibleHoy(), venue.horariosLibresHoy());
    }

    private RowMapper<VenueResponse> venueRowMapper() {
        return (rs, rowNum) -> {
            String image = rs.getString("imagen_url");
            String verStatus = hasVerificationColumn ? rs.getString("estado_verificacion") : null;
            boolean isVerified = "VERIFICADA".equalsIgnoreCase(verStatus);
            int reviewsCount = rs.getInt("resenas_count");
            return new VenueResponse(
                    String.valueOf(rs.getInt("id_sede")),
                    rs.getObject("id_dueno") == null ? null : rs.getObject("id_dueno").toString(),
                    rs.getString("nombre"),
                    rs.getString("direccion"),
                    Objects.toString(rs.getString("distrito_nombre"), ""),
                    Objects.toString(rs.getString("ciudad_nombre"), ""),
                    rs.getString("descripcion"),
                    image,
                    nullableDouble(rs, "latitud"),
                    nullableDouble(rs, "longitud"),
                    nullableDouble(rs, "rating"),
                    rs.getString("telefono"),
                    rs.getBigDecimal("tarifa_base") == null ? 80 : rs.getBigDecimal("tarifa_base").doubleValue(),
                    image == null || image.isBlank() ? List.of() : List.of(image),
                    List.of(),
                    List.of(),
                    verStatus,
                    isVerified,
                    reviewsCount,
                    false,
                    0);
        };
    }

    private RowMapper<CourtDto> courtRowMapper() {
        return (rs, rowNum) -> {
            String tipo = rs.getString("tipo");
            String superficie = rs.getString("superficie");
            boolean techada = rs.getBoolean("techada");
            String cobertura = rs.wasNull() ? "" : techada ? "Techada" : "Al Aire Libre";
            BigDecimal price = rs.getBigDecimal("precio_hora");
            BigDecimal nightPrice = rs.getBigDecimal("precio_hora_noche");
            Time nightStart = rs.getTime("hora_inicio_noche");
            double dayRate = price == null ? 80 : price.doubleValue();
            double nightRate = nightPrice == null ? dayRate : nightPrice.doubleValue();
            String nightHourStr = nightStart == null ? "18:00" : formatTime(nightStart);
            Array equipment = rs.getArray("equipamiento");
            List<String> features = List.of();
            if (equipment != null) {
                try {
                    features = java.util.Arrays.stream((Object[]) equipment.getArray())
                            .filter(java.util.Objects::nonNull).map(Object::toString).toList();
                } finally {
                    equipment.free();
                }
            }
            return new CourtDto(
                    String.valueOf(rs.getInt("id_cancha")),
                    rs.getString("nombre_numero"),
                    tipo == null ? "" : tipo,
                    tipo == null ? "" : tipo,
                    superficie == null ? "" : superficie,
                    cobertura,
                    techada,
                    "A".equals(rs.getString("estado")),
                    dayRate,
                    nightRate,
                    nightHourStr,
                    rs.getString("foto_url"), rs.getInt("id_sede"), features);
        };
    }

    private String courtsSql(String whereClause) {
        return """
                select c.id_cancha, c.id_sede, c.nombre_numero, c.techada, c.foto_url, c.superficie, c.estado,
                       tc.nombre as tipo, c.equipamiento,
                       coalesce(min(case when t.hora_inicio = tb.min_start then t.precio end), min(t.precio), 80) as precio_hora,
                       coalesce(max(case when tb.max_start > tb.min_start and t.hora_inicio = tb.max_start then t.precio end),
                                max(t.precio), 80) as precio_hora_noche,
                       case when tb.max_start > tb.min_start and tb.max_start < time '23:00:00' then tb.max_start
                            when tb.min_start >= time '17:00:00' and tb.min_start < time '23:00:00' then tb.min_start
                       end as hora_inicio_noche
                from cancha c
                left join tipo_cancha tc on tc.id_tipo_cancha = c.id_tipo_cancha
                left join (
                    select id_cancha, min(hora_inicio) as min_start, max(hora_inicio) as max_start
                    from tarifa_cancha
                    where estado = 'A'
                    group by id_cancha
                ) tb on tb.id_cancha = c.id_cancha
                left join tarifa_cancha t on t.id_cancha = c.id_cancha and t.estado = 'A'
                """ + whereClause + """
                group by c.id_cancha, c.id_sede, c.nombre_numero, c.techada, c.foto_url, c.superficie, c.estado, tc.nombre, c.equipamiento, tb.min_start, tb.max_start
                """;
    }

    private void syncTarifas(int canchaId, CourtRequest request) {
        double precio = request.precioHora();
        double nocturno = request.precioHoraNoche() == null ? precio : request.precioHoraNoche();
        String rawNightStart = request.horaInicioNoche() == null || request.horaInicioNoche().isBlank()
                ? "18:00"
                : request.horaInicioNoche().trim();
        LocalTime inicioNoche;
        try { inicioNoche = LocalTime.parse(rawNightStart); }
        catch (RuntimeException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Hora nocturna invalida"); }
        if (!Double.isFinite(precio) || !Double.isFinite(nocturno) || precio < 0 || nocturno < 0
                || inicioNoche.getSecond() != 0
                || !inicioNoche.isAfter(LocalTime.of(8, 0)) || !inicioNoche.isBefore(LocalTime.of(23, 0))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tarifas o franja nocturna invalidas");
        }
        jdbc.update("update tarifa_cancha set estado = 'I', fecmod = now(), usmod = 'API' where id_cancha = ?", canchaId);
        for (int day = 0; day <= 6; day++) {
            jdbc.update("""
                    insert into tarifa_cancha (id_cancha, dia_semana, hora_inicio, hora_fin, precio, estado, usucre, pccre)
                    values (?, ?, ?, ?, ?, 'A', 'API', 'SPRING')
                    """, canchaId, day, Time.valueOf("08:00:00"), Time.valueOf(inicioNoche), BigDecimal.valueOf(precio));
            jdbc.update("""
                    insert into tarifa_cancha (id_cancha, dia_semana, hora_inicio, hora_fin, precio, estado, usucre, pccre)
                    values (?, ?, ?, '23:00:00', ?, 'A', 'API', 'SPRING')
                    """, canchaId, day, Time.valueOf(inicioNoche), BigDecimal.valueOf(nocturno));
        }
    }

    private int courtTypeId(String tipo) {
        String normalized = normalize(tipo);
        String token = normalized.contains("11") ? "11"
                : normalized.contains("9") ? "9"
                : normalized.contains("8") ? "8"
                : normalized.contains("7") ? "7"
                : normalized.contains("6") ? "6"
                : normalized.contains("5") ? "5"
                : normalized.contains("playa") ? "playa"
                : normalized;
        return lookupCatalogId(
                "tipo_cancha",
                "id_tipo_cancha",
                token,
                "Fútbol 7",
                "No existe un tipo de cancha activo para registrar la cancha");
    }

    private boolean matchesLocation(VenueResponse venue, String ciudad, String distrito) {
        boolean cityOk = ciudad == null || ciudad.isBlank() || foldText(venue.ciudad()).equals(foldText(ciudad));
        boolean districtOk = distrito == null || distrito.isBlank() || foldText(venue.distrito()).equals(foldText(distrito));
        return cityOk && districtOk;
    }

    private boolean matchesSport(VenueResponse venue, String deporte) {
        if (deporte == null || deporte.isBlank() || "all".equalsIgnoreCase(deporte.trim())) {
            return true;
        }
        String needle = expandSportQuery(deporte);
        return venue.canchas().stream()
                .filter(CourtDto::disponible)
                .anyMatch(c -> {
                    String candidate = foldText((c.formato() == null ? "" : c.formato()) + " " + (c.tipo() == null ? "" : c.tipo()));
                    return candidate.contains(needle) || needle.contains(candidate);
                });
    }

    private static String expandSportQuery(String raw) {
        String folded = foldText(raw).replace('-', ' ');
        return switch (folded) {
            case "f5", "futbol 5" -> "futbol 5";
            case "f6", "futbol 6" -> "futbol 6";
            case "f7", "futbol 7" -> "futbol 7";
            case "f8", "futbol 8" -> "futbol 8";
            case "f9", "futbol 9" -> "futbol 9";
            case "f11", "futbol 11" -> "futbol 11";
            case "playa", "futbol playa" -> "futbol playa";
            default -> folded;
        };
    }

    private static String foldText(String raw) {
        if (raw == null) return "";
        String decomposed = Normalizer.normalize(raw.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}", "").replaceAll("\\s+", " ");
    }

    private LocalDate parseOptionalDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return LocalDate.parse(raw.trim());
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha debe tener formato YYYY-MM-DD");
        }
    }

    private Integer parseOptionalHour(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim();
        try {
            if (clean.matches("^\\d{1,2}$")) {
                int h = Integer.parseInt(clean);
                if (h < 0 || h > 23) throw new IllegalArgumentException();
                return h;
            }
            LocalTime parsed = LocalTime.parse(clean.length() == 4 ? "0" + clean : clean);
            return parsed.getHour();
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La hora debe tener formato HH:mm (00:00 a 23:00)");
        }
    }

    private record VenueScheduleRow(int sedeId, int dayOfWeek, int openHour, int closeHour, boolean active) {}
    private record OccupiedSlotRow(int courtId, LocalDate date, LocalTime start, LocalTime end) {}
    private record BlockSlotRow(int courtId, LocalDateTime start, LocalDateTime end) {}

    private List<VenueResponse> enrichAndFilterAvailability(
            List<VenueResponse> venues, LocalDate today, LocalDate targetDate, Integer targetHour) {
        List<Integer> sedeIds = venues.stream().map(v -> Integer.parseInt(v.id())).toList();
        List<Integer> courtIds = venues.stream()
                .flatMap(v -> v.canchas().stream())
                .filter(CourtDto::disponible)
                .map(c -> Integer.parseInt(c.id()))
                .toList();
        if (courtIds.isEmpty()) {
            return targetDate != null ? List.of() : venues;
        }

        String sedePlaceholders = String.join(",", sedeIds.stream().map(id -> "?").toList());
        Map<Integer, List<VenueScheduleRow>> schedulesBySede = new HashMap<>();
        jdbc.query(
                "select id_sede, dia_semana, apertura, cierre, estado from tipo_horario where id_sede in (" + sedePlaceholders + ")",
                rs -> {
                    Time ap = rs.getTime("apertura");
                    Time ci = rs.getTime("cierre");
                    int openH = ap == null ? 8 : ap.toLocalTime().getHour();
                    int closeRaw = ci == null ? 23 : ci.toLocalTime().getHour();
                    int closeH = (closeRaw == 0 || closeRaw < openH) ? 24 : closeRaw;
                    VenueScheduleRow row = new VenueScheduleRow(
                            rs.getInt("id_sede"),
                            rs.getInt("dia_semana"),
                            openH,
                            closeH,
                            !"I".equalsIgnoreCase(rs.getString("estado")));
                    schedulesBySede.computeIfAbsent(row.sedeId(), k -> new ArrayList<>()).add(row);
                },
                sedeIds.toArray());

        LocalDate minDate = (targetDate != null && targetDate.isBefore(today)) ? targetDate : today;
        LocalDate maxDate = (targetDate != null && targetDate.isAfter(today)) ? targetDate : today;
        String courtPlaceholders = String.join(",", courtIds.stream().map(id -> "?").toList());

        List<Object> bookingArgs = new ArrayList<>(courtIds);
        bookingArgs.add(minDate);
        bookingArgs.add(maxDate);
        Map<Integer, List<OccupiedSlotRow>> bookingsByCourt = new HashMap<>();
        jdbc.query("""
                        select r.id_cancha, r.fecha_reserva, r.hora_inicio, r.hora_fin
                        from reserva r
                        join estado_reserva er on er.id_estado_reserva = r.id_estado_reserva
                        where r.id_cancha in (""" + courtPlaceholders + """
                        )
                          and r.fecha_reserva between ? and ?
                          and r.estado = 'A'
                          and er.estado = 'A'
                          and (lower(er.nombre) like '%pend%' or lower(er.nombre) like '%confirm%' or lower(er.nombre) like '%aprob%' or lower(er.nombre) like '%complet%' or lower(er.nombre) like '%final%' or lower(er.nombre) like '%jug%')
                        """,
                rs -> {
                    LocalDate f = rs.getObject("fecha_reserva", LocalDate.class);
                    Time hi = rs.getTime("hora_inicio");
                    Time hf = rs.getTime("hora_fin");
                    if (f != null && hi != null && hf != null) {
                        int cId = rs.getInt("id_cancha");
                        bookingsByCourt.computeIfAbsent(cId, k -> new ArrayList<>())
                                .add(new OccupiedSlotRow(cId, f, hi.toLocalTime(), hf.toLocalTime()));
                    }
                },
                bookingArgs.toArray());

        List<Object> blockArgs = new ArrayList<>(courtIds);
        blockArgs.add(maxDate.plusDays(1).atStartOfDay());
        blockArgs.add(minDate.atStartOfDay());
        Map<Integer, List<BlockSlotRow>> blocksByCourt = new HashMap<>();
        jdbc.query("""
                        select id_cancha, fecha_inicio, fecha_fin
                        from bloqueo_mantenimiento
                        where id_cancha in (""" + courtPlaceholders + """
                        )
                          and estado = 'A'
                          and fecha_inicio < ?
                          and fecha_fin > ?
                        """,
                rs -> {
                    LocalDateTime fi = toLocalDateTime(rs, "fecha_inicio");
                    LocalDateTime ff = toLocalDateTime(rs, "fecha_fin");
                    if (fi != null && ff != null) {
                        int cId = rs.getInt("id_cancha");
                        blocksByCourt.computeIfAbsent(cId, k -> new ArrayList<>())
                                .add(new BlockSlotRow(cId, fi, ff));
                    }
                },
                blockArgs.toArray());

        int currentHourToday = LocalTime.now(clock).getHour();
        List<VenueResponse> output = new ArrayList<>();
        for (VenueResponse v : venues) {
            int sedeId = Integer.parseInt(v.id());
            List<VenueScheduleRow> schedules = schedulesBySede.getOrDefault(sedeId, List.of());
            int freeToday = countFreeHoursForDate(
                    v.canchas(), schedules, bookingsByCourt, blocksByCourt, today, today, currentHourToday, null);

            if (targetDate != null) {
                int freeTarget = countFreeHoursForDate(
                        v.canchas(), schedules, bookingsByCourt, blocksByCourt, targetDate, today, currentHourToday, targetHour);
                if (freeTarget <= 0) {
                    continue;
                }
            }

            output.add(new VenueResponse(
                    v.id(), v.ownerId(), v.nombre(), v.direccion(), v.distrito(), v.ciudad(),
                    v.descripcion(), v.portadaUrl(), v.latitud(), v.longitud(), v.rating(),
                    v.telefono(), v.tarifaBase(), v.fotos(), v.amenidades(), v.canchas(),
                    v.estadoVerificacion(), v.verificada(),
                    v.resenasCount(), freeToday > 0, freeToday));
        }
        return output;
    }

    private int countFreeHoursForDate(
            List<CourtDto> courts,
            List<VenueScheduleRow> schedules,
            Map<Integer, List<OccupiedSlotRow>> bookingsByCourt,
            Map<Integer, List<BlockSlotRow>> blocksByCourt,
            LocalDate date,
            LocalDate today,
            int currentHourToday,
            Integer specificHour) {
        if (date.isBefore(today)) {
            return 0;
        }
        int dayOfWeek = date.getDayOfWeek().getValue() % 7;
        VenueScheduleRow matchedSchedule = schedules.stream()
                .filter(s -> s.dayOfWeek() == dayOfWeek || (dayOfWeek == 0 && s.dayOfWeek() == 7))
                .findFirst()
                .orElse(null);
        if (matchedSchedule != null && !matchedSchedule.active()) {
            return 0;
        }
        int openH = matchedSchedule != null ? matchedSchedule.openHour() : 8;
        int closeH = matchedSchedule != null ? matchedSchedule.closeHour() : 23;
        int fromH = specificHour != null ? specificHour : openH;
        int toH = specificHour != null ? specificHour + 1 : closeH;
        if (specificHour != null && (specificHour < openH || specificHour >= closeH)) {
            return 0;
        }

        int freeCount = 0;
        for (CourtDto court : courts) {
            if (!court.disponible()) continue;
            int courtId = Integer.parseInt(court.id());
            List<OccupiedSlotRow> bookings = bookingsByCourt.getOrDefault(courtId, List.of());
            List<BlockSlotRow> blocks = blocksByCourt.getOrDefault(courtId, List.of());

            for (int h = fromH; h < toH; h++) {
                if (date.equals(today) && h <= currentHourToday) {
                    continue;
                }
                if (isHourFree(date, h, bookings, blocks)) {
                    freeCount++;
                }
            }
        }
        return freeCount;
    }

    private static boolean isHourFree(
            LocalDate date, int hour, List<OccupiedSlotRow> bookings, List<BlockSlotRow> blocks) {
        LocalTime slotStart = LocalTime.of(hour, 0);
        LocalDateTime slotStartDt = date.atTime(slotStart);
        LocalDateTime slotEndDt = slotStartDt.plusHours(1);

        for (OccupiedSlotRow b : bookings) {
            if (!b.date().equals(date)) continue;
            LocalDateTime bStart = date.atTime(b.start());
            LocalDateTime bEnd = !b.end().isAfter(b.start()) ? date.plusDays(1).atTime(b.end()) : date.atTime(b.end());
            if (bStart.isBefore(slotEndDt) && bEnd.isAfter(slotStartDt)) {
                return false;
            }
        }
        for (BlockSlotRow blk : blocks) {
            if (blk.start().isBefore(slotEndDt) && blk.end().isAfter(slotStartDt)) {
                return false;
            }
        }
        return true;
    }

    private String ciudad(int distritoId) {
        return jdbc.query("""
                        select p.nombre
                        from distrito d
                        join provincia p on p.id_provincia = d.id_provincia
                        where d.id_distrito = ?
                        limit 1
                        """,
                (rs, rowNum) -> rs.getString("nombre"),
                distritoId).stream().findFirst().orElse("");
    }

    private String distrito(int distritoId) {
        return jdbc.query("select nombre from distrito where id_distrito = ? limit 1",
                (rs, rowNum) -> rs.getString("nombre"),
                distritoId).stream().findFirst().orElse("");
    }

    private Double nullableDouble(ResultSet rs, String column) throws java.sql.SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : value;
    }

    private Array textArray(Connection connection, List<String> values) throws java.sql.SQLException {
        return connection.createArrayOf("text", values == null ? new String[0] : values.toArray(String[]::new));
    }
}
