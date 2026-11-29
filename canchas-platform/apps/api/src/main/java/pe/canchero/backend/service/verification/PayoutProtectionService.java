package pe.canchero.backend.service.verification;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.Roles;
import pe.canchero.backend.service.verification.VerificationModels.BookingProblemReportDto;
import pe.canchero.backend.service.verification.VerificationModels.BookingProblemReportRequest;
import pe.canchero.backend.service.verification.VerificationModels.HeldPayoutDto;
import pe.canchero.backend.service.verification.VerificationModels.ResolveProblemRequest;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Capa 5 anti-fraude:
 * - Calcula la disponibilidad contable del saldo; no custodia ni transfiere fondos.
 * - Permite al jugador reportar problemas ("La cancha no existe", "No me dejaron entrar") congelando
 *   su disponibilidad contable y registrando solicitudes de devolución pendientes.
 */
@Service
public class PayoutProtectionService {

    private static final ZoneId LIMA_ZONE = ZoneId.of("America/Lima");
    private static final Set<String> VALID_REASONS =
            Set.of("CANCHA_NO_EXISTE", "NO_DEJARON_ENTRAR", "NO_COINCIDE_RESERVA", "OTRO");

    private final JdbcTemplate jdbc;
    private final int standardHoldHours;
    private final int newVenueHoldDays;
    private final Clock clock;

    public PayoutProtectionService(JdbcTemplate jdbc) {
        this(jdbc, 24, 7, Clock.system(LIMA_ZONE));
    }

    @Autowired
    public PayoutProtectionService(
            JdbcTemplate jdbc,
            @Value("${OWNER_STANDARD_HOLD_HOURS:24}") int standardHoldHours,
            @Value("${OWNER_NEW_VENUE_HOLD_DAYS:7}") int newVenueHoldDays) {
        this(jdbc, standardHoldHours, newVenueHoldDays, Clock.system(LIMA_ZONE));
    }

    public PayoutProtectionService(
            JdbcTemplate jdbc, int standardHoldHours, int newVenueHoldDays, Clock clock) {
        this.jdbc = jdbc;
        this.standardHoldHours = Math.max(1, standardHoldHours);
        this.newVenueHoldDays = Math.max(1, newVenueHoldDays);
        this.clock = clock;
    }

    public void registerHeldPayoutIfReady(
            int bookingId, BigDecimal grossAmount, BigDecimal netOwnerAmount) {
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select to_regclass('public.retencion_pago_dueno') is not null",
                        Boolean.class))) {
            return;
        }
        var rows =
                jdbc.queryForList(
                        """
                        select r.fecha_reserva, r.hora_inicio, r.hora_fin,
                               c.id_sede, s.id_dueno, coalesce(s.dias_retencion_pago, 7) as dias_retencion_pago
                        from public.reserva r
                        join public.cancha c on c.id_cancha = r.id_cancha
                        join public.sede s on s.id_sede = c.id_sede
                        where r.id_reserva = ?
                        """,
                        bookingId);
        if (rows.isEmpty()) {
            return;
        }
        var row = rows.getFirst();
        UUID ownerId = (UUID) row.get("id_dueno");
        if (ownerId == null) {
            return;
        }
        int venueId = ((Number) row.get("id_sede")).intValue();
        LocalDate date = ((Date) row.get("fecha_reserva")).toLocalDate();
        LocalTime start = ((Time) row.get("hora_inicio")).toLocalTime();
        LocalTime end = ((Time) row.get("hora_fin")).toLocalTime();
        LocalDate endDate = !end.isAfter(start) ? date.plusDays(1) : date;
        Instant matchEndAt = LocalDateTime.of(endDate, end).atZone(LIMA_ZONE).toInstant();

        Integer maturedCount =
                jdbc.queryForObject(
                        """
                        select count(*) from public.retencion_pago_dueno
                        where id_sede = ? and estado in ('DISPONIBLE', 'LIBERADO')
                        """,
                        Integer.class,
                        venueId);
        boolean isNewVenueRule = maturedCount == null || maturedCount < 5;
        Instant now = clock.instant();
        Instant base = matchEndAt.isAfter(now) ? matchEndAt : now;
        Instant releasableFrom =
                isNewVenueRule
                        ? base.plus(Math.max(newVenueHoldDays, ((Number) row.get("dias_retencion_pago")).intValue()), ChronoUnit.DAYS)
                        : matchEndAt.plus(standardHoldHours, ChronoUnit.HOURS);

        jdbc.update(
                """
                insert into public.retencion_pago_dueno (
                    id_reserva, id_sede, id_dueno, monto_bruto, monto_neto_dueno,
                    fin_partido_en, liberable_desde, sede_nueva_regla, estado
                ) values (?, ?, ?, ?, ?, ?, ?, ?, 'RETENIDO')
                on conflict (id_reserva) do nothing
                """,
                bookingId,
                venueId,
                ownerId,
                grossAmount,
                netOwnerAmount,
                Timestamp.from(matchEndAt),
                Timestamp.from(releasableFrom),
                isNewVenueRule);
    }

    @Transactional
    public BookingProblemReportDto reportProblem(
            AuthUserDto player, int bookingId, BookingProblemReportRequest req) {
        UUID playerId = parseUuid(player.id());
        if (req == null || req.reasonCode() == null || req.description() == null) {
            throw error(HttpStatus.BAD_REQUEST, "Indica el motivo y detalle del problema");
        }
        String code = req.reasonCode().trim().toUpperCase(Locale.ROOT);
        if (!VALID_REASONS.contains(code)) {
            throw error(HttpStatus.BAD_REQUEST, "Motivo de reporte inválido");
        }
        String desc = req.description().strip();
        if (desc.length() < 10 || desc.length() > 1000) {
            throw error(HttpStatus.BAD_REQUEST, "Describe el problema con al menos 10 caracteres (máx. 1000)");
        }

        var rows =
                jdbc.queryForList(
                        """
                        select r.id_reserva, c.id_sede, r.monto_total, r.adelanto
                        from public.reserva r
                        join public.cancha c on c.id_cancha = r.id_cancha
                        left join public.cliente cli on cli.id_cliente = r.id_cliente
                        where r.id_reserva = ?
                          and (r.id_usuario = ? or cli.id_usuario = ?)
                        """,
                        bookingId,
                        playerId,
                        playerId);
        if (rows.isEmpty()) {
            throw error(HttpStatus.FORBIDDEN, "Solo el titular de la reserva puede reportar un problema");
        }

        Boolean already =
                jdbc.queryForObject(
                        "select exists(select 1 from public.reporte_problema_reserva where id_reserva = ? and id_jugador = ?)",
                        Boolean.class,
                        bookingId,
                        playerId);
        if (Boolean.TRUE.equals(already)) {
            throw error(HttpStatus.CONFLICT, "Ya registraste un reporte para esta reserva");
        }

        int venueId = ((Number) rows.getFirst().get("id_sede")).intValue();
        UUID reportId = UUID.randomUUID();
        jdbc.update(
                """
                insert into public.reporte_problema_reserva
                    (id_reporte, id_reserva, id_jugador, id_sede, motivo_codigo, descripcion, estado)
                values (?, ?, ?, ?, ?, ?, 'ABIERTO')
                """,
                reportId,
                bookingId,
                playerId,
                venueId,
                code,
                desc);

        // Congelar de inmediato cualquier pago retenido al dueño mientras se resuelve el reclamo
        jdbc.update(
                """
                update public.retencion_pago_dueno
                set estado = 'EN_DISPUTA',
                    motivo_bloqueo = ?,
                    actualizado_en = now()
                where id_reserva = ? and estado in ('RETENIDO', 'DISPONIBLE', 'LIBERADO')
                """,
                "Reporte de jugador: " + code,
                bookingId);

        return requireReportById(reportId);
    }

    @Transactional
    public BookingProblemReportDto resolveProblemReport(
            AuthUserDto admin, UUID reportId, ResolveProblemRequest req) {
        requireAdmin(admin);
        UUID adminId = parseUuid(admin.id());
        BookingProblemReportDto report = requireReportById(reportId);
        if (!"ABIERTO".equals(report.status()) && !"EN_REVISION".equals(report.status())) {
            throw error(HttpStatus.CONFLICT, "Este reporte ya fue resuelto");
        }
        String notes = req != null && req.notes() != null ? req.notes().strip() : "";
        if (notes.length() < 5) {
            throw error(HttpStatus.BAD_REQUEST, "Agrega una nota breve explicando la resolución");
        }
        boolean refund = req != null && req.approveRefund();
        String nextStatus = refund ? "REEMBOLSO_PENDIENTE" : "RECHAZADO";

        jdbc.update(
                """
                update public.reporte_problema_reserva
                set estado = ?,
                    resolucion_notas = ?,
                    resuelto_por = ?,
                    resuelto_en = now()
                where id_reporte = ?
                """,
                nextStatus,
                notes,
                adminId,
                reportId);

        if (refund) {
            // Aprobar la solicitud no acredita una devolución del proveedor.
            // Se mantiene la congelación hasta conciliar una devolución real.
            jdbc.update("update public.retencion_pago_dueno set estado='EN_DISPUTA', motivo_bloqueo=?, actualizado_en=now() where id_reserva=?",
                    "Devolución aprobada, pendiente de confirmación del proveedor: " + notes, report.bookingId());
        } else {
            jdbc.update(
                    """
                    update public.retencion_pago_dueno
                    set estado = 'RETENIDO',
                        motivo_bloqueo = null,
                        actualizado_en = now()
                    where id_reserva = ? and estado = 'EN_DISPUTA'
                    """,
                    report.bookingId());
        }

        return requireReportById(reportId);
    }

    @Transactional
    public int releaseMaturedPayouts() {
        if (!Boolean.TRUE.equals(
                jdbc.queryForObject(
                        "select to_regclass('public.retencion_pago_dueno') is not null",
                        Boolean.class))) {
            return 0;
        }
        Instant now = clock.instant();
        List<Integer> maturedBookings =
                jdbc.queryForList(
                        """
                        select rp.id_reserva
                        from public.retencion_pago_dueno rp
                        join public.sede s on s.id_sede = rp.id_sede
                        where rp.estado = 'RETENIDO'
                          and rp.liberable_desde <= ?
                          and s.estado = 'A'
                          and s.estado_verificacion = 'VERIFICADA'
                          and not exists (
                              select 1 from public.reporte_problema_reserva rpr
                              where rpr.id_reserva = rp.id_reserva
                                and rpr.estado in ('ABIERTO', 'EN_REVISION', 'REEMBOLSO_PENDIENTE', 'REEMBOLSADO')
                          )
                        limit 100
                        """,
                        Integer.class,
                        Timestamp.from(now));

        int count = 0;
        for (Integer bookingId : maturedBookings) {
            int updated =
                    jdbc.update(
                            """
                            update public.retencion_pago_dueno
                            set estado = 'DISPONIBLE',
                                actualizado_en = now()
                            where id_reserva = ? and estado = 'RETENIDO'
                            """,
                            bookingId);
            if (updated == 1) {
                jdbc.update(
                        "update public.pago_reserva set estado_liquidacion = 'disponible' where id_reserva = ? and estado = 'A' and estado_liquidacion in ('retenido','aprobado')",
                        bookingId);
                count++;
            }
        }
        return count;
    }

    public List<BookingProblemReportDto> listMyReports(AuthUserDto player) {
        UUID playerId = parseUuid(player.id());
        return jdbc.query(reportSelectSql() + " where rpr.id_jugador = ? order by rpr.creado_en desc", this::mapReport, playerId);
    }

    public List<BookingProblemReportDto> listAdminReports(AuthUserDto admin) {
        requireAdmin(admin);
        return jdbc.query(reportSelectSql() + " order by rpr.creado_en desc limit 200", this::mapReport);
    }

    public List<HeldPayoutDto> listAdminPayouts(AuthUserDto admin) {
        requireAdmin(admin);
        return jdbc.query(
                """
                select rp.id_retencion, rp.id_reserva, rp.id_sede, s.nombre, rp.id_dueno,
                       rp.monto_bruto, rp.monto_neto_dueno, rp.fin_partido_en, rp.liberable_desde,
                       rp.sede_nueva_regla, rp.estado, rp.liberado_en, rp.motivo_bloqueo
                from public.retencion_pago_dueno rp
                join public.sede s on s.id_sede = rp.id_sede
                order by rp.creado_en desc
                limit 200
                """,
                (rs, n) -> {
                    Timestamp relTs = rs.getTimestamp(12);
                    return new HeldPayoutDto(
                            rs.getObject(1, UUID.class),
                            rs.getInt(2),
                            rs.getInt(3),
                            rs.getString(4),
                            rs.getObject(5, UUID.class),
                            rs.getBigDecimal(6).doubleValue(),
                            rs.getBigDecimal(7).doubleValue(),
                            rs.getTimestamp(8).toInstant(),
                            rs.getTimestamp(9).toInstant(),
                            rs.getBoolean(10),
                            rs.getString(11),
                            relTs == null ? null : relTs.toInstant(),
                            rs.getString(13));
                });
    }

    private BookingProblemReportDto requireReportById(UUID reportId) {
        return jdbc.query(reportSelectSql() + " where rpr.id_reporte = ?", this::mapReport, reportId)
                .stream()
                .findFirst()
                .orElseThrow(() -> error(HttpStatus.NOT_FOUND, "Reporte no encontrado"));
    }

    private static String reportSelectSql() {
        return """
                select rpr.id_reporte, rpr.id_reserva, rpr.id_jugador, rpr.id_sede, s.nombre as venue_name,
                       r.fecha_reserva, r.hora_inicio, r.hora_fin, coalesce(r.adelanto, r.monto_total),
                       rpr.motivo_codigo, rpr.descripcion, rpr.estado, rpr.resolucion_notas,
                       rpr.resuelto_en, rpr.creado_en
                from public.reporte_problema_reserva rpr
                join public.reserva r on r.id_reserva = rpr.id_reserva
                join public.sede s on s.id_sede = rpr.id_sede
                """;
    }

    private BookingProblemReportDto mapReport(java.sql.ResultSet rs, int rowNum)
            throws java.sql.SQLException {
        LocalTime start = rs.getTime(7).toLocalTime();
        LocalTime end = rs.getTime(8).toLocalTime();
        String slot = start.toString().substring(0, 5) + " - " + end.toString().substring(0, 5);
        Timestamp resTs = rs.getTimestamp(14);
        return new BookingProblemReportDto(
                rs.getObject(1, UUID.class),
                rs.getInt(2),
                rs.getObject(3, UUID.class),
                rs.getInt(4),
                rs.getString(5),
                rs.getDate(6).toString(),
                slot,
                rs.getBigDecimal(9).doubleValue(),
                rs.getString(10),
                rs.getString(11),
                rs.getString(12),
                rs.getString(13),
                resTs == null ? null : resTs.toInstant(),
                rs.getTimestamp(15).toInstant());
    }

    private static void requireAdmin(AuthUserDto actor) {
        if (actor == null || !Roles.isSuperAdmin(actor.rol())) {
            throw error(HttpStatus.FORBIDDEN, "Solo el administrador de plataforma puede gestionar reclamos y liquidaciones");
        }
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw.trim());
        } catch (Exception ex) {
            throw error(HttpStatus.BAD_REQUEST, "Identificador inválido");
        }
    }

    private static ResponseStatusException error(HttpStatus status, String message) {
        return new ResponseStatusException(status, message);
    }
}
