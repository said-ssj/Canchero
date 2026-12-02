package pe.canchero.backend.service.alerts;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.JdbcSupport;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Connection;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Campanita por sede, alertas de disponibilidad ("Avísame cuando haya cancha libre"),
 * bandeja interna de notificaciones y control anti-spam (Fase 8).
 */
@Service
public class VenueAlertService extends JdbcSupport {

    public static final String TYPE_AVAILABILITY = "disponibilidad";
    public static final String TYPE_PROMOTIONS = "promociones";
    public static final String TYPE_NEWS = "novedades";
    public static final String TYPE_BOOKING_REMINDER = "recordatorio_reserva";
    public static final String TYPE_VENUE_CHANGES = "cambios_sede";

    public static final List<String> ALL_TYPES = List.of(
            TYPE_AVAILABILITY,
            TYPE_PROMOTIONS,
            TYPE_NEWS,
            TYPE_BOOKING_REMINDER,
            TYPE_VENUE_CHANGES);

    public enum DispatchOutcome {
        CREATED,
        GROUPED,
        RATE_LIMITED,
        SKIPPED
    }

    public record ChannelCapabilitiesDto(
            boolean inApp,
            boolean email,
            boolean whatsapp,
            int dailyLimitPerUser,
            int groupingWindowMinutes) {}

    public record VenueSubscriptionDto(
            String id,
            int sedeId,
            String sedeNombre,
            String distrito,
            String ciudad,
            List<String> tipos,
            String canal,
            boolean activa,
            String createdAt,
            String updatedAt) {}

    public record UpsertSubscriptionRequest(Boolean activa, List<String> tipos, String canal) {}

    public record AvailabilityWatchDto(
            String id,
            Integer sedeId,
            String sedeNombre,
            String distrito,
            String deporte,
            String fecha,
            String horaInicio,
            String horaFin,
            String canal,
            boolean activa,
            String ultimoAvisoEn,
            String createdAt) {}

    public record CreateAvailabilityWatchRequest(
            Integer sedeId,
            String distrito,
            String deporte,
            String fecha,
            String horaInicio,
            String horaFin,
            String canal) {}

    public record ToggleAvailabilityWatchRequest(Boolean activa) {}

    public record UserNotificationDto(
            String id,
            Integer sedeId,
            String sedeNombre,
            String tipo,
            String canal,
            String titulo,
            String mensaje,
            String enlace,
            int eventosAgrupados,
            boolean leida,
            String leidaEn,
            String createdAt,
            String updatedAt) {}

    public record AlertsSummaryDto(
            List<VenueSubscriptionDto> subscriptions,
            List<AvailabilityWatchDto> availabilityWatches,
            List<UserNotificationDto> notifications,
            int unreadCount,
            int todayCount,
            int dailyLimit,
            ChannelCapabilitiesDto channels) {}

    private static final DateTimeFormatter DATE_HUMAN = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final VenueAlertProperties properties;
    private final Clock clock;

    @Autowired
    public VenueAlertService(JdbcTemplate jdbc, VenueAlertProperties properties) {
        this(jdbc, properties, Clock.system(LIMA_ZONE));
    }

    public VenueAlertService(JdbcTemplate jdbc, VenueAlertProperties properties, Clock clock) {
        super(jdbc);
        this.properties = properties == null ? VenueAlertProperties.defaultsForTests() : properties;
        this.clock = clock == null ? Clock.system(LIMA_ZONE) : clock;
    }

    public boolean schemaReady() {
        try {
            jdbc.queryForList("select 1 from public.sede_suscripciones where 1 = 0");
            jdbc.queryForList("select 1 from public.alerta_disponibilidad where 1 = 0");
            jdbc.queryForList("select 1 from public.notificacion_usuario where 1 = 0");
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    private void requireSchemaReady() {
        if (!schemaReady()) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "El sistema de campanitas y alertas está pendiente de migración");
        }
    }

    public AlertsSummaryDto summary(AuthUserDto user) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        LocalDate todayLima = LocalDate.now(clock);

        List<VenueSubscriptionDto> subscriptions = listSubscriptions(userId);
        List<AvailabilityWatchDto> watches = listAvailabilityWatches(userId);
        List<UserNotificationDto> notifications = listNotifications(userId, 50);

        Integer unreadCount = jdbc.queryForObject(
                "select count(*) from public.notificacion_usuario where user_id = ? and leida = false",
                Integer.class,
                userId);
        Integer todayCount = jdbc.queryForObject(
                "select count(*) from public.notificacion_usuario where user_id = ? and fecha_lima = ?",
                Integer.class,
                userId,
                Date.valueOf(todayLima));

        return new AlertsSummaryDto(
                subscriptions,
                watches,
                notifications,
                unreadCount == null ? 0 : unreadCount,
                todayCount == null ? 0 : todayCount,
                properties.dailyLimitPerUser(),
                new ChannelCapabilitiesDto(
                        true,
                        properties.emailEnabled(),
                        properties.whatsappEnabled(),
                        properties.dailyLimitPerUser(),
                        properties.groupingWindowMinutes()));
    }

    @Transactional
    public VenueSubscriptionDto upsertSubscription(AuthUserDto user, int sedeId, UpsertSubscriptionRequest req) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        requireActiveVenue(sedeId);

        String canal = validateAndNormalizeChannel(req == null ? null : req.canal());

        var existingRows = jdbc.queryForList(
                "select id_suscripcion, tipos, activa from public.sede_suscripciones where user_id = ? and sede_id = ?",
                userId,
                sedeId);
        boolean exists = !existingRows.isEmpty();

        List<String> resolvedTypes;
        if (req == null || req.tipos() == null) {
            resolvedTypes = exists
                    ? extractStringArray(existingRows.getFirst().get("tipos"), ALL_TYPES)
                    : ALL_TYPES;
        } else {
            resolvedTypes = validateAndNormalizeTypes(req.tipos());
        }

        boolean activa;
        if (req != null && req.activa() != null) {
            activa = req.activa();
        } else if (req != null && req.tipos() != null) {
            activa = !resolvedTypes.isEmpty();
        } else {
            activa = true;
        }
        if (resolvedTypes.isEmpty()) {
            activa = false;
        }

        List<String> storedTypes = List.copyOf(resolvedTypes);
        boolean finalActiva = activa;
        Instant now = clock.instant();

        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    insert into public.sede_suscripciones (user_id, sede_id, tipos, canal, activa, created_at, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?)
                    on conflict (user_id, sede_id) do update
                        set tipos = excluded.tipos,
                            canal = excluded.canal,
                            activa = excluded.activa,
                            updated_at = excluded.updated_at
                    """);
            ps.setObject(1, userId);
            ps.setInt(2, sedeId);
            ps.setArray(3, toSqlTextArray(con, storedTypes));
            ps.setString(4, canal);
            ps.setBoolean(5, finalActiva);
            ps.setTimestamp(6, Timestamp.from(now));
            ps.setTimestamp(7, Timestamp.from(now));
            return ps;
        });

        return getSubscription(userId, sedeId).orElseThrow();
    }

    @Transactional
    public void deleteSubscription(AuthUserDto user, int sedeId) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        jdbc.update("delete from public.sede_suscripciones where user_id = ? and sede_id = ?", userId, sedeId);
    }

    @Transactional
    public AvailabilityWatchDto createAvailabilityWatch(AuthUserDto user, CreateAvailabilityWatchRequest req) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completa los datos de tu alerta.");
        }

        String canal = validateAndNormalizeChannel(req.canal());
        LocalDate fecha = parseFutureOrTodayDate(req.fecha());
        LocalTime horaInicio = parseTimeStrict(req.horaInicio(), "hora de inicio");
        LocalTime horaFin = parseTimeStrict(req.horaFin(), "hora de fin");
        if (!horaFin.isAfter(horaInicio)) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "La hora de fin debe ser posterior a la hora de inicio.");
        }

        Integer sedeId = req.sedeId();
        String distrito = cleanOptionalText(req.distrito(), 120);
        String deporte = cleanOptionalText(req.deporte(), 80);

        if (sedeId != null) {
            VenueTarget venue = requireActiveVenue(sedeId);
            if (distrito == null && venue.distrito() != null && !venue.distrito().isBlank()) {
                distrito = venue.distrito().trim();
            }
        } else if (distrito == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Elige una sede o indica el distrito para activar la alerta.");
        }

        Integer activeWatches = jdbc.queryForObject(
                "select count(*) from public.alerta_disponibilidad where user_id = ? and activa = true",
                Integer.class,
                userId);
        if (activeWatches != null && activeWatches >= properties.maxAvailabilityWatchesPerUser()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Alcanzaste el máximo de " + properties.maxAvailabilityWatchesPerUser()
                            + " alertas activas de disponibilidad.");
        }

        UUID watchId = jdbc.queryForObject("""
                insert into public.alerta_disponibilidad
                    (user_id, sede_id, distrito, deporte, fecha, hora_inicio, hora_fin, canal, activa, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, true, ?, ?)
                returning id_alerta
                """,
                UUID.class,
                userId,
                sedeId,
                distrito,
                deporte,
                Date.valueOf(fecha),
                Time.valueOf(horaInicio),
                Time.valueOf(horaFin),
                canal,
                Timestamp.from(clock.instant()),
                Timestamp.from(clock.instant()));

        if (sedeId != null) {
            ensureAvailabilityTypeEnabledOnSubscription(userId, sedeId, canal);
        }

        return getAvailabilityWatch(userId, Objects.requireNonNull(watchId)).orElseThrow();
    }

    @Transactional
    public AvailabilityWatchDto toggleAvailabilityWatch(AuthUserDto user, UUID watchId, boolean activa) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        if (watchId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador de alerta inválido.");
        }
        int updated = jdbc.update("""
                update public.alerta_disponibilidad
                set activa = ?, updated_at = ?
                where id_alerta = ? and user_id = ?
                """, activa, Timestamp.from(clock.instant()), watchId, userId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Alerta no encontrada.");
        }
        return getAvailabilityWatch(userId, watchId).orElseThrow();
    }

    @Transactional
    public void deleteAvailabilityWatch(AuthUserDto user, UUID watchId) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        if (watchId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador de alerta inválido.");
        }
        int deleted = jdbc.update(
                "delete from public.alerta_disponibilidad where id_alerta = ? and user_id = ?",
                watchId,
                userId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Alerta no encontrada.");
        }
    }

    @Transactional
    public void markNotificationRead(AuthUserDto user, UUID notificationId) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        if (notificationId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Identificador de notificación inválido.");
        }
        Instant now = clock.instant();
        int updated = jdbc.update("""
                update public.notificacion_usuario
                set leida = true, leida_en = coalesce(leida_en, ?), updated_at = ?
                where id_notificacion = ? and user_id = ?
                """, Timestamp.from(now), Timestamp.from(now), notificationId, userId);
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Notificación no encontrada.");
        }
    }

    @Transactional
    public void markAllNotificationsRead(AuthUserDto user) {
        requireSchemaReady();
        UUID userId = requireUserId(user);
        Instant now = clock.instant();
        jdbc.update("""
                update public.notificacion_usuario
                set leida = true, leida_en = ?, updated_at = ?
                where user_id = ? and leida = false
                """, Timestamp.from(now), Timestamp.from(now), userId);
    }

    // ------------------------------------------------------------------------
    // Motor anti-spam (agrupación en ventana + tope diario) y hooks de dominio
    // ------------------------------------------------------------------------

    @Transactional
    public DispatchOutcome emitNotification(
            UUID userId,
            Integer sedeId,
            String tipo,
            String groupingKey,
            String title,
            String message,
            String link) {
        if (userId == null || !ALL_TYPES.contains(tipo) || !schemaReady()) {
            return DispatchOutcome.SKIPPED;
        }
        String safeTitle = truncate(title == null || title.isBlank() ? "Nueva alerta en Canchero" : title.trim(), 160);
        String safeMessage = message == null || message.isBlank() ? safeTitle : message.trim();
        String safeGroup = truncate(groupingKey == null || groupingKey.isBlank() ? tipo : groupingKey.trim(), 160);
        String safeLink = cleanOptionalText(link, 240);

        Instant now = clock.instant();
        Instant windowStart = now.minusSeconds(properties.groupingWindowMinutes() * 60L);
        LocalDate todayLima = LocalDate.now(clock);

        var existingGroup = jdbc.queryForList("""
                select id_notificacion, eventos_agrupados, titulo
                from public.notificacion_usuario
                where user_id = ?
                  and tipo = ?
                  and clave_agrupacion = ?
                  and leida = false
                  and fecha_lima = ?
                  and updated_at >= ?
                order by updated_at desc
                limit 1
                """, userId, tipo, safeGroup, Date.valueOf(todayLima), Timestamp.from(windowStart));

        if (!existingGroup.isEmpty()) {
            var row = existingGroup.getFirst();
            UUID existingId = (UUID) row.get("id_notificacion");
            int nextCount = ((Number) row.get("eventos_agrupados")).intValue() + 1;
            String baseTitle = stripCountSuffix(safeTitle);
            String groupedTitle = truncate(baseTitle + " (" + nextCount + " avisos)", 160);
            jdbc.update("""
                    update public.notificacion_usuario
                    set eventos_agrupados = ?,
                        titulo = ?,
                        mensaje = ?,
                        enlace = coalesce(?, enlace),
                        updated_at = ?
                    where id_notificacion = ?
                    """, nextCount, groupedTitle, safeMessage, safeLink, Timestamp.from(now), existingId);
            return DispatchOutcome.GROUPED;
        }

        Integer sentToday = jdbc.queryForObject(
                "select count(*) from public.notificacion_usuario where user_id = ? and fecha_lima = ?",
                Integer.class,
                userId,
                Date.valueOf(todayLima));
        if (sentToday != null && sentToday >= properties.dailyLimitPerUser()) {
            return DispatchOutcome.RATE_LIMITED;
        }

        jdbc.update("""
                insert into public.notificacion_usuario
                    (user_id, sede_id, tipo, canal, clave_agrupacion, titulo, mensaje, enlace,
                     eventos_agrupados, leida, fecha_lima, created_at, updated_at)
                values (?, ?, ?, 'in_app', ?, ?, ?, ?, 1, false, ?, ?, ?)
                """,
                userId,
                sedeId,
                tipo,
                safeGroup,
                safeTitle,
                safeMessage,
                safeLink,
                Date.valueOf(todayLima),
                Timestamp.from(now),
                Timestamp.from(now));
        return DispatchOutcome.CREATED;
    }

    @Transactional
    public void notifySlotFreed(
            int sedeId,
            int courtId,
            LocalDate fecha,
            LocalTime slotStart,
            LocalTime slotEnd,
            String courtName,
            UUID excludeUserId) {
        if (!schemaReady() || fecha == null || slotStart == null || slotEnd == null) {
            return;
        }
        try {
            var venueOpt = findVenueTarget(sedeId);
            if (venueOpt.isEmpty()) return;
            VenueTarget venue = venueOpt.get();

            String courtSport = resolveCourtSportLabel(courtId);
            String venueDistrict = venue.distrito() == null ? "" : venue.distrito().trim();
            LocalTime effectiveSlotEnd = (slotEnd.equals(LocalTime.MIDNIGHT) && slotStart.isAfter(LocalTime.NOON))
                    ? LocalTime.of(23, 59, 59)
                    : slotEnd;

            var watchers = jdbc.queryForList("""
                    select a.id_alerta, a.user_id, a.sede_id, a.distrito, a.deporte,
                           s.activa as sub_activa, s.tipos as sub_tipos
                    from public.alerta_disponibilidad a
                    left join public.sede_suscripciones s
                        on s.user_id = a.user_id and s.sede_id = ?
                    where a.activa = true
                      and a.fecha = ?
                      and a.hora_inicio < ?
                      and a.hora_fin > ?
                      and (a.sede_id = ? or a.sede_id is null)
                    """,
                    sedeId,
                    Date.valueOf(fecha),
                    Time.valueOf(effectiveSlotEnd),
                    Time.valueOf(slotStart),
                    sedeId);

            String humanRange = formatShortTime(slotStart) + " - " + formatShortTime(slotEnd);
            String humanDate = fecha.format(DATE_HUMAN);
            String labelCourt = courtName == null || courtName.isBlank() ? "cancha" : courtName.trim();
            String foldedVenueDistrict = foldText(venueDistrict);

            for (var w : watchers) {
                UUID watcherId = (UUID) w.get("id_alerta");
                UUID targetUserId = (UUID) w.get("user_id");
                if (targetUserId == null || targetUserId.equals(excludeUserId)) {
                    continue;
                }
                if (w.get("sede_id") == null) {
                    String watchedDistrict = foldText(Objects.toString(w.get("distrito"), ""));
                    if (watchedDistrict.isEmpty() || !watchedDistrict.equals(foldedVenueDistrict)) {
                        continue;
                    }
                }

                // Si el usuario tiene una suscripción explícita para esta sede y desactivó la campana o disponibilidad, se respeta.
                Boolean subActiva = (Boolean) w.get("sub_activa");
                if (subActiva != null) {
                    if (!subActiva) continue;
                    List<String> subTypes = extractStringArray(w.get("sub_tipos"), List.of());
                    if (!subTypes.contains(TYPE_AVAILABILITY)) continue;
                }

                String watchedSport = (String) w.get("deporte");
                if (watchedSport != null && !watchedSport.isBlank() && !matchesSportLabel(watchedSport, courtSport, labelCourt)) {
                    continue;
                }

                String title = "Cancha libre en " + venue.nombre();
                String msg = "Se liberó " + labelCourt + " para el " + humanDate + " de " + humanRange + ".";
                DispatchOutcome outcome = emitNotification(
                        targetUserId,
                        sedeId,
                        TYPE_AVAILABILITY,
                        "disp-" + sedeId + "-" + fecha,
                        title,
                        msg,
                        "/sedes/" + sedeId);
                if (outcome == DispatchOutcome.CREATED || outcome == DispatchOutcome.GROUPED) {
                    jdbc.update(
                            "update public.alerta_disponibilidad set ultimo_aviso_en = ?, updated_at = ? where id_alerta = ?",
                            Timestamp.from(clock.instant()),
                            Timestamp.from(clock.instant()),
                            watcherId);
                }
            }
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("No se pudo emitir alerta de disponibilidad ({})", ex.getMessage());
        }
    }

    @Transactional
    public void notifyBookingChangedByVenue(
            int sedeId,
            UUID playerUserId,
            String actionLabel,
            LocalDate fecha,
            LocalTime start,
            LocalTime end,
            String courtName) {
        if (!schemaReady() || playerUserId == null || fecha == null) return;
        try {
            // Es la reserva del propio jugador: se avisa salvo que haya apagado este tipo en la sede.
            if (hasOptedOut(playerUserId, sedeId, TYPE_VENUE_CHANGES)) {
                return;
            }
            var venueOpt = findVenueTarget(sedeId);
            if (venueOpt.isEmpty()) return;
            VenueTarget venue = venueOpt.get();
            String range = (start != null && end != null)
                    ? " (" + formatShortTime(start) + " - " + formatShortTime(end) + ")"
                    : "";
            String title = actionLabel + " en " + venue.nombre();
            String msg = "La sede actualizó tu reserva en "
                    + (courtName == null || courtName.isBlank() ? "tu cancha" : courtName.trim())
                    + " para el " + fecha.format(DATE_HUMAN) + range + ".";
            emitNotification(
                    playerUserId,
                    sedeId,
                    TYPE_VENUE_CHANGES,
                    "cambio-reserva-" + sedeId + "-" + fecha,
                    title,
                    msg,
                    "/itinerario");
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("No se pudo emitir alerta de cambio de sede ({})", ex.getMessage());
        }
    }

    @Transactional
    public void notifyPricePromotion(int sedeId, String courtName, BigDecimal oldPrice, BigDecimal newPrice) {
        if (!schemaReady() || oldPrice == null || newPrice == null || newPrice.compareTo(oldPrice) >= 0) {
            return;
        }
        try {
            var venueOpt = findVenueTarget(sedeId);
            if (venueOpt.isEmpty()) return;
            VenueTarget venue = venueOpt.get();
            LocalDate today = LocalDate.now(clock);
            String labelCourt = courtName == null || courtName.isBlank() ? "una cancha" : courtName.trim();
            String msg = labelCourt + " bajó de S/ " + formatMoney(oldPrice) + " a S/ " + formatMoney(newPrice) + "/hora.";

            for (UUID targetUser : subscribedUsersForType(sedeId, TYPE_PROMOTIONS)) {
                emitNotification(
                        targetUser,
                        sedeId,
                        TYPE_PROMOTIONS,
                        "promo-" + sedeId + "-" + today,
                        "Nueva tarifa promocional en " + venue.nombre(),
                        msg,
                        "/sedes/" + sedeId);
            }
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("No se pudo emitir alerta de promoción ({})", ex.getMessage());
        }
    }

    @Transactional
    public void notifyNewCourt(int sedeId, String courtName, String sportLabel) {
        if (!schemaReady()) return;
        try {
            var venueOpt = findVenueTarget(sedeId);
            if (venueOpt.isEmpty()) return;
            VenueTarget venue = venueOpt.get();
            LocalDate today = LocalDate.now(clock);
            String labelCourt = courtName == null || courtName.isBlank() ? "Nueva cancha" : courtName.trim();
            String detailSport = sportLabel == null || sportLabel.isBlank() ? "" : " (" + sportLabel.trim() + ")";
            String msg = venue.nombre() + " habilitó " + labelCourt + detailSport + " para reservar.";

            for (UUID targetUser : subscribedUsersForType(sedeId, TYPE_NEWS)) {
                emitNotification(
                        targetUser,
                        sedeId,
                        TYPE_NEWS,
                        "nov-cancha-" + sedeId + "-" + today,
                        "Nueva cancha en " + venue.nombre(),
                        msg,
                        "/sedes/" + sedeId);
            }
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("No se pudo emitir alerta de novedades ({})", ex.getMessage());
        }
    }

    @Transactional
    public void notifyVenueHoursChanged(int sedeId) {
        if (!schemaReady()) return;
        try {
            var venueOpt = findVenueTarget(sedeId);
            if (venueOpt.isEmpty()) return;
            VenueTarget venue = venueOpt.get();
            LocalDate today = LocalDate.now(clock);

            for (UUID targetUser : subscribedUsersForType(sedeId, TYPE_NEWS)) {
                emitNotification(
                        targetUser,
                        sedeId,
                        TYPE_NEWS,
                        "nov-horario-" + sedeId + "-" + today,
                        "Nuevos horarios en " + venue.nombre(),
                        venue.nombre() + " actualizó sus horarios de atención semanal.",
                        "/sedes/" + sedeId);
            }
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("No se pudo emitir alerta de horario ({})", ex.getMessage());
        }
    }

    @Transactional
    public void notifyCourtDeactivated(int sedeId, String courtName) {
        if (!schemaReady()) return;
        try {
            var venueOpt = findVenueTarget(sedeId);
            if (venueOpt.isEmpty()) return;
            VenueTarget venue = venueOpt.get();
            LocalDate today = LocalDate.now(clock);
            String labelCourt = courtName == null || courtName.isBlank() ? "una de sus canchas" : courtName.trim();

            for (UUID targetUser : subscribedUsersForType(sedeId, TYPE_VENUE_CHANGES)) {
                emitNotification(
                        targetUser,
                        sedeId,
                        TYPE_VENUE_CHANGES,
                        "cambio-cancha-" + sedeId + "-" + today,
                        "Cambio operativo en " + venue.nombre(),
                        venue.nombre() + " puso temporalmente fuera de servicio " + labelCourt + ".",
                        "/sedes/" + sedeId);
            }
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("No se pudo emitir alerta de mantenimiento ({})", ex.getMessage());
        }
    }

    @Scheduled(fixedDelayString = "${ALERTS_REMINDER_POLL_MS:60000}", initialDelay = 45000)
    @Transactional
    public void enqueueUpcomingBookingReminders() {
        if (!schemaReady()) return;
        try {
            Instant now = clock.instant();
            Timestamp windowFrom = Timestamp.from(now.plusSeconds(15 * 60L));
            Timestamp windowTo = Timestamp.from(now.plusSeconds(2 * 3600L));

            var upcoming = jdbc.queryForList("""
                    select r.id_reserva,
                           coalesce(r.id_usuario, cl.id_usuario) as player_user_id,
                           s.id_sede,
                           s.nombre as sede_nombre,
                           c.nombre_numero as cancha_nombre,
                           r.fecha_reserva,
                           r.hora_inicio,
                           r.hora_fin
                    from public.reserva r
                    join public.estado_reserva er on er.id_estado_reserva = r.id_estado_reserva
                    join public.cancha c on c.id_cancha = r.id_cancha
                    join public.sede s on s.id_sede = c.id_sede
                    left join public.cliente cl on cl.id_cliente = r.id_cliente
                    left join public.sede_suscripciones sub
                        on sub.user_id = coalesce(r.id_usuario, cl.id_usuario)
                       and sub.sede_id = s.id_sede
                    where r.estado = 'A'
                      and er.estado = 'A'
                      and (lower(er.nombre) like '%confirm%' or lower(er.nombre) like '%aprob%')
                      and (sub.user_id is null or (sub.activa = true and ? = any(sub.tipos)))
                      and (r.fecha_reserva + r.hora_inicio) at time zone 'America/Lima' between ? and ?
                    """,
                    TYPE_BOOKING_REMINDER,
                    windowFrom,
                    windowTo);

            for (var row : upcoming) {
                UUID userId = (UUID) row.get("player_user_id");
                if (userId == null) continue;
                int bookingId = ((Number) row.get("id_reserva")).intValue();
                int sedeId = ((Number) row.get("id_sede")).intValue();
                LocalDate fecha = toLocalDate(row.get("fecha_reserva"));
                LocalTime start = toLocalTime(row.get("hora_inicio"));
                LocalTime end = toLocalTime(row.get("hora_fin"));
                if (fecha == null || start == null) continue;

                String dedupeKey = "rec-" + bookingId + "-" + fecha + "-" + formatShortTime(start);
                Integer alreadySent = jdbc.queryForObject("""
                        select count(*) from public.notificacion_usuario
                        where user_id = ? and tipo = ? and clave_agrupacion = ?
                        """, Integer.class, userId, TYPE_BOOKING_REMINDER, dedupeKey);
                if (alreadySent != null && alreadySent > 0) {
                    continue;
                }

                String venueName = Objects.toString(row.get("sede_nombre"), "tu sede");
                String courtName = Objects.toString(row.get("cancha_nombre"), "cancha");
                String range = formatShortTime(start) + (end == null ? "" : " - " + formatShortTime(end));
                emitNotification(
                        userId,
                        sedeId,
                        TYPE_BOOKING_REMINDER,
                        dedupeKey,
                        "Tu partido en " + venueName + " se acerca",
                        "Recuerda tu reserva en " + courtName + " hoy " + fecha.format(DATE_HUMAN) + " de " + range + ".",
                        "/itinerario");
            }
        } catch (RuntimeException ex) {
            LoggerFactory.getLogger(getClass()).warn("No se pudieron encolar recordatorios ({})", ex.getMessage());
        }
    }

    // ------------------------------------------------------------------------
    // Helpers internos
    // ------------------------------------------------------------------------

    private record VenueTarget(int id, String nombre, String distrito) {}

    private Optional<VenueTarget> findVenueTarget(int sedeId) {
        return jdbc.query("""
                select s.id_sede, s.nombre, coalesce(d.nombre, '') as distrito_nombre
                from public.sede s
                left join public.distrito d on d.id_distrito = s.id_distrito
                where s.id_sede = ? and s.estado = 'A'
                """,
                (rs, n) -> new VenueTarget(rs.getInt(1), rs.getString(2), rs.getString(3)),
                sedeId).stream().findFirst();
    }

    private VenueTarget requireActiveVenue(int sedeId) {
        return findVenueTarget(sedeId).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Sede no encontrada o inactiva."));
    }

    private List<VenueSubscriptionDto> listSubscriptions(UUID userId) {
        return jdbc.query("""
                select sub.id_suscripcion, sub.sede_id, s.nombre as sede_nombre,
                       coalesce(d.nombre, '') as distrito_nombre,
                       coalesce(p.nombre, '') as ciudad_nombre,
                       sub.tipos, sub.canal, sub.activa, sub.created_at, sub.updated_at
                from public.sede_suscripciones sub
                join public.sede s on s.id_sede = sub.sede_id
                left join public.distrito d on d.id_distrito = s.id_distrito
                left join public.provincia p on p.id_provincia = d.id_provincia
                where sub.user_id = ? and s.estado = 'A'
                order by sub.activa desc, sub.updated_at desc
                """,
                (rs, n) -> new VenueSubscriptionDto(
                        rs.getObject("id_suscripcion", UUID.class).toString(),
                        rs.getInt("sede_id"),
                        rs.getString("sede_nombre"),
                        rs.getString("distrito_nombre"),
                        rs.getString("ciudad_nombre"),
                        extractSqlArray(rs.getArray("tipos")),
                        rs.getString("canal"),
                        rs.getBoolean("activa"),
                        toIso(rs.getTimestamp("created_at")),
                        toIso(rs.getTimestamp("updated_at"))),
                userId);
    }

    private Optional<VenueSubscriptionDto> getSubscription(UUID userId, int sedeId) {
        return jdbc.query("""
                select sub.id_suscripcion, sub.sede_id, s.nombre as sede_nombre,
                       coalesce(d.nombre, '') as distrito_nombre,
                       coalesce(p.nombre, '') as ciudad_nombre,
                       sub.tipos, sub.canal, sub.activa, sub.created_at, sub.updated_at
                from public.sede_suscripciones sub
                join public.sede s on s.id_sede = sub.sede_id
                left join public.distrito d on d.id_distrito = s.id_distrito
                left join public.provincia p on p.id_provincia = d.id_provincia
                where sub.user_id = ? and sub.sede_id = ?
                """,
                (rs, n) -> new VenueSubscriptionDto(
                        rs.getObject("id_suscripcion", UUID.class).toString(),
                        rs.getInt("sede_id"),
                        rs.getString("sede_nombre"),
                        rs.getString("distrito_nombre"),
                        rs.getString("ciudad_nombre"),
                        extractSqlArray(rs.getArray("tipos")),
                        rs.getString("canal"),
                        rs.getBoolean("activa"),
                        toIso(rs.getTimestamp("created_at")),
                        toIso(rs.getTimestamp("updated_at"))),
                userId,
                sedeId).stream().findFirst();
    }

    private List<AvailabilityWatchDto> listAvailabilityWatches(UUID userId) {
        return jdbc.query("""
                select a.id_alerta, a.sede_id, s.nombre as sede_nombre, a.distrito, a.deporte,
                       a.fecha, a.hora_inicio, a.hora_fin, a.canal, a.activa, a.ultimo_aviso_en, a.created_at
                from public.alerta_disponibilidad a
                left join public.sede s on s.id_sede = a.sede_id
                where a.user_id = ?
                order by a.activa desc, a.fecha asc, a.hora_inicio asc
                """,
                (rs, n) -> new AvailabilityWatchDto(
                        rs.getObject("id_alerta", UUID.class).toString(),
                        nullableInt(rs.getObject("sede_id")),
                        rs.getString("sede_nombre"),
                        rs.getString("distrito"),
                        rs.getString("deporte"),
                        rs.getObject("fecha", LocalDate.class).toString(),
                        formatShortTime(rs.getTime("hora_inicio").toLocalTime()),
                        formatShortTime(rs.getTime("hora_fin").toLocalTime()),
                        rs.getString("canal"),
                        rs.getBoolean("activa"),
                        toIso(rs.getTimestamp("ultimo_aviso_en")),
                        toIso(rs.getTimestamp("created_at"))),
                userId);
    }

    private Optional<AvailabilityWatchDto> getAvailabilityWatch(UUID userId, UUID watchId) {
        return jdbc.query("""
                select a.id_alerta, a.sede_id, s.nombre as sede_nombre, a.distrito, a.deporte,
                       a.fecha, a.hora_inicio, a.hora_fin, a.canal, a.activa, a.ultimo_aviso_en, a.created_at
                from public.alerta_disponibilidad a
                left join public.sede s on s.id_sede = a.sede_id
                where a.user_id = ? and a.id_alerta = ?
                """,
                (rs, n) -> new AvailabilityWatchDto(
                        rs.getObject("id_alerta", UUID.class).toString(),
                        nullableInt(rs.getObject("sede_id")),
                        rs.getString("sede_nombre"),
                        rs.getString("distrito"),
                        rs.getString("deporte"),
                        rs.getObject("fecha", LocalDate.class).toString(),
                        formatShortTime(rs.getTime("hora_inicio").toLocalTime()),
                        formatShortTime(rs.getTime("hora_fin").toLocalTime()),
                        rs.getString("canal"),
                        rs.getBoolean("activa"),
                        toIso(rs.getTimestamp("ultimo_aviso_en")),
                        toIso(rs.getTimestamp("created_at"))),
                userId,
                watchId).stream().findFirst();
    }

    private List<UserNotificationDto> listNotifications(UUID userId, int limit) {
        return jdbc.query("""
                select n.id_notificacion, n.sede_id, s.nombre as sede_nombre, n.tipo, n.canal,
                       n.titulo, n.mensaje, n.enlace, n.eventos_agrupados, n.leida,
                       n.leida_en, n.created_at, n.updated_at
                from public.notificacion_usuario n
                left join public.sede s on s.id_sede = n.sede_id
                where n.user_id = ?
                order by n.leida asc, n.updated_at desc
                limit ?
                """,
                (rs, n) -> new UserNotificationDto(
                        rs.getObject("id_notificacion", UUID.class).toString(),
                        nullableInt(rs.getObject("sede_id")),
                        rs.getString("sede_nombre"),
                        rs.getString("tipo"),
                        rs.getString("canal"),
                        rs.getString("titulo"),
                        rs.getString("mensaje"),
                        rs.getString("enlace"),
                        rs.getInt("eventos_agrupados"),
                        rs.getBoolean("leida"),
                        toIso(rs.getTimestamp("leida_en")),
                        toIso(rs.getTimestamp("created_at")),
                        toIso(rs.getTimestamp("updated_at"))),
                userId,
                limit);
    }

    private void ensureAvailabilityTypeEnabledOnSubscription(UUID userId, int sedeId, String canal) {
        var existing = jdbc.queryForList(
                "select tipos, activa from public.sede_suscripciones where user_id = ? and sede_id = ?",
                userId,
                sedeId);
        Instant now = clock.instant();
        if (existing.isEmpty()) {
            jdbc.update(con -> {
                var ps = con.prepareStatement("""
                        insert into public.sede_suscripciones (user_id, sede_id, tipos, canal, activa, created_at, updated_at)
                        values (?, ?, ?, ?, true, ?, ?)
                        """);
                ps.setObject(1, userId);
                ps.setInt(2, sedeId);
                ps.setArray(3, toSqlTextArray(con, ALL_TYPES));
                ps.setString(4, canal);
                ps.setTimestamp(5, Timestamp.from(now));
                ps.setTimestamp(6, Timestamp.from(now));
                return ps;
            });
            return;
        }
        List<String> currentTypes = extractStringArray(existing.getFirst().get("tipos"), ALL_TYPES);
        if (!currentTypes.contains(TYPE_AVAILABILITY) || !Boolean.TRUE.equals(existing.getFirst().get("activa"))) {
            List<String> next = new ArrayList<>(currentTypes);
            if (!next.contains(TYPE_AVAILABILITY)) {
                next.addFirst(TYPE_AVAILABILITY);
            }
            List<String> normalized = validateAndNormalizeTypes(next);
            jdbc.update(con -> {
                var ps = con.prepareStatement("""
                        update public.sede_suscripciones
                        set tipos = ?, activa = true, updated_at = ?
                        where user_id = ? and sede_id = ?
                        """);
                ps.setArray(1, toSqlTextArray(con, normalized));
                ps.setTimestamp(2, Timestamp.from(now));
                ps.setObject(3, userId);
                ps.setInt(4, sedeId);
                return ps;
            });
        }
    }

    private List<UUID> subscribedUsersForType(int sedeId, String tipo) {
        return jdbc.queryForList("""
                select sub.user_id
                from public.sede_suscripciones sub
                join public.usuario u on u.id_usuario = sub.user_id
                where sub.sede_id = ?
                  and sub.activa = true
                  and u.estado = 'A'
                  and ? = any(sub.tipos)
                """, UUID.class, sedeId, tipo);
    }

    /** Sin suscripción = avisos de sus propias reservas activos; con suscripción se respeta su elección. */
    private boolean hasOptedOut(UUID userId, int sedeId, String tipo) {
        Integer count = jdbc.queryForObject("""
                select count(*) from public.sede_suscripciones
                where user_id = ? and sede_id = ? and not (activa = true and ? = any(tipos))
                """, Integer.class, userId, sedeId, tipo);
        return count != null && count > 0;
    }

    private String resolveCourtSportLabel(int courtId) {
        var rows = jdbc.queryForList("""
                select coalesce(tc.nombre, '')
                from public.cancha c
                left join public.tipo_cancha tc on tc.id_tipo_cancha = c.id_tipo_cancha
                where c.id_cancha = ?
                """, String.class, courtId);
        return rows.isEmpty() ? "" : Objects.toString(rows.getFirst(), "");
    }

    private static boolean matchesSportLabel(String expected, String courtSport, String courtName) {
        String needle = foldText(expected);
        if (needle.isEmpty()) return true;
        String foldedSport = foldText(courtSport);
        String hay = (foldedSport + " " + foldText(courtName)).trim();
        return hay.contains(needle) || (!foldedSport.isEmpty() && needle.contains(foldedSport));
    }

    private static String foldText(String raw) {
        if (raw == null) return "";
        String decomposed = Normalizer.normalize(raw.trim().toLowerCase(Locale.ROOT), Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}", "").replaceAll("\\s+", " ");
    }

    private UUID requireUserId(AuthUserDto user) {
        if (user == null || user.id() == null || user.id().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Debes iniciar sesión para gestionar alertas.");
        }
        try {
            return UUID.fromString(user.id().trim());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sesión de usuario inválida.");
        }
    }

    private String validateAndNormalizeChannel(String raw) {
        String canal = raw == null || raw.isBlank() ? "in_app" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (canal) {
            case "in_app" -> "in_app";
            case "email" -> {
                if (!properties.emailEnabled()) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "Por ahora solo está activo el canal en la app. Correo electrónico estará disponible próximamente.");
                }
                yield "email";
            }
            case "whatsapp" -> {
                if (!properties.whatsappEnabled()) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_REQUEST,
                            "WhatsApp aún no está conectado; por ahora solo puedes activar alertas en la app.");
                }
                yield "whatsapp";
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Canal de notificación no válido.");
        };
    }

    private List<String> validateAndNormalizeTypes(List<String> raw) {
        Set<String> picked = new LinkedHashSet<>();
        for (String item : raw) {
            if (item == null || item.isBlank()) continue;
            String code = item.trim().toLowerCase(Locale.ROOT);
            if (!ALL_TYPES.contains(code)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tipo de alerta no reconocido: " + item);
            }
            picked.add(code);
        }
        // Mantener orden canónico para respuestas determinísticas
        return ALL_TYPES.stream().filter(picked::contains).toList();
    }

    private LocalDate parseFutureOrTodayDate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica la fecha para tu alerta.");
        }
        LocalDate date;
        try {
            date = LocalDate.parse(raw.trim());
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha debe tener formato YYYY-MM-DD.");
        }
        if (date.isBefore(LocalDate.now(clock))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "No puedes crear alertas de disponibilidad para fechas pasadas.");
        }
        return date;
    }

    private LocalTime parseTimeStrict(String raw, String fieldName) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Indica la " + fieldName + ".");
        }
        String clean = raw.trim();
        if (clean.length() == 4 && clean.charAt(1) == ':') {
            clean = "0" + clean;
        }
        try {
            return LocalTime.parse(clean);
        } catch (RuntimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Formato inválido para " + fieldName + " (usa HH:mm).");
        }
    }

    private static String cleanOptionalText(String raw, int maxLen) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) return "";
        return value.length() <= maxLen ? value : value.substring(0, maxLen);
    }

    private static String stripCountSuffix(String title) {
        return title.replaceAll("\\s*\\(\\d+\\s+avisos\\)$", "").trim();
    }

    private static String formatShortTime(LocalTime time) {
        return time == null ? "" : time.format(TIME_FORMAT);
    }

    private static String formatMoney(BigDecimal value) {
        BigDecimal scaled = value.stripTrailingZeros();
        return scaled.scale() <= 0 ? scaled.toPlainString() : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static String toIso(Timestamp ts) {
        return ts == null ? null : ts.toInstant().toString();
    }

    private static Integer nullableInt(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    private static LocalDate toLocalDate(Object value) {
        if (value instanceof LocalDate d) return d;
        if (value instanceof Date d) return d.toLocalDate();
        return value == null ? null : LocalDate.parse(value.toString());
    }

    private static LocalTime toLocalTime(Object value) {
        if (value instanceof LocalTime t) return t;
        if (value instanceof Time t) return t.toLocalTime();
        return value == null ? null : LocalTime.parse(value.toString());
    }

    private static Array toSqlTextArray(Connection con, List<String> values) throws java.sql.SQLException {
        return con.createArrayOf("text", values.toArray(String[]::new));
    }

    private static List<String> extractSqlArray(Array sqlArray) throws java.sql.SQLException {
        if (sqlArray == null) return List.of();
        try {
            Object raw = sqlArray.getArray();
            if (raw instanceof Object[] items) {
                return Arrays.stream(items).filter(Objects::nonNull).map(Object::toString).toList();
            }
            return List.of();
        } finally {
            sqlArray.free();
        }
    }

    private static List<String> extractStringArray(Object raw, List<String> fallback) {
        if (raw == null) return fallback;
        if (raw instanceof Array sqlArray) {
            try {
                return extractSqlArray(sqlArray);
            } catch (Exception ex) {
                return fallback;
            }
        }
        if (raw instanceof Object[] items) {
            return Arrays.stream(items).filter(Objects::nonNull).map(Object::toString).toList();
        }
        return fallback;
    }
}
