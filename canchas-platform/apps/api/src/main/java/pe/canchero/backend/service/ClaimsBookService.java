package pe.canchero.backend.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Pattern;

/**
 * Libro de Reclamaciones virtual (Ley N.° 29571 y Ley N.° 31435 - plazo máximo 15 días hábiles).
 */
@Service
public class ClaimsBookService extends JdbcSupport {

    private static final int BUSINESS_DAYS_LIMIT = 15;
    private static final int MAX_IP_SUBMISSIONS_WINDOW = 5;
    private static final long RATE_WINDOW_SECONDS = 15 * 60L;
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$");

    public record CreateClaimRequest(
            String consumidorNombres,
            String tipoDocumento,
            String numeroDocumento,
            String domicilio,
            String telefono,
            String correo,
            Boolean esMenor,
            String padreTutor,
            String bienContratado,
            BigDecimal montoReclamado,
            String codigoReserva,
            String descripcionBien,
            String tipoHoja,
            String detalle,
            String pedido) {}

    public record ClaimReceiptDto(
            String id,
            String codigoHoja,
            String fechaRegistro,
            String fechaLimiteRespuesta,
            String consumidorNombres,
            String tipoDocumento,
            String numeroDocumento,
            String domicilio,
            String telefono,
            String correo,
            boolean esMenor,
            String padreTutor,
            String bienContratado,
            BigDecimal montoReclamado,
            String codigoReserva,
            String descripcionBien,
            String tipoHoja,
            String detalle,
            String pedido,
            String estado,
            String respuestaProveedor,
            String respondidoEn) {}

    private final Clock clock;
    private final Map<String, Deque<Instant>> ipBuckets = new ConcurrentHashMap<>();

    @Autowired
    public ClaimsBookService(JdbcTemplate jdbc) {
        this(jdbc, Clock.system(LIMA_ZONE));
    }

    public ClaimsBookService(JdbcTemplate jdbc, Clock clock) {
        super(jdbc);
        this.clock = clock == null ? Clock.system(LIMA_ZONE) : clock;
    }

    private void requireSchemaReady() {
        try {
            jdbc.queryForList("select 1 from public.libro_reclamaciones where 1 = 0");
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "El Libro de Reclamaciones está pendiente de migración en base de datos.");
        }
    }

    @Transactional
    public ClaimReceiptDto submit(CreateClaimRequest req, AuthUserDto optionalUser, String clientIp) {
        requireSchemaReady();
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completa los datos de tu hoja de reclamación.");
        }

        String nombres = requireLength(req.consumidorNombres(), "nombre completo", 3, 160);
        String tipoDoc = normalizeEnum(req.tipoDocumento(), "tipo de documento", List.of("DNI", "CE", "PASAPORTE", "RUC"));
        String numDoc = validateDocumentNumber(tipoDoc, req.numeroDocumento());
        String domicilio = requireLength(req.domicilio(), "domicilio", 5, 240);
        String telefono = validatePhone(req.telefono());
        String correo = validateEmail(req.correo());

        boolean esMenor = Boolean.TRUE.equals(req.esMenor());
        String padreTutor = null;
        if (esMenor) {
            padreTutor = requireLength(req.padreTutor(), "nombre del padre, madre o tutor", 3, 160);
        }

        String bienContratado = normalizeEnum(req.bienContratado(), "bien contratado", List.of("SERVICIO", "PRODUCTO"));
        BigDecimal monto = validateAmount(req.montoReclamado());
        String codigoReserva = cleanOptional(req.codigoReserva(), 64);
        String descripcionBien = requireLength(req.descripcionBien(), "descripción del servicio o producto", 5, 300);
        String tipoHoja = normalizeEnum(req.tipoHoja(), "tipo (Reclamo o Queja)", List.of("RECLAMO", "QUEJA"));
        String detalle = requireLength(req.detalle(), "detalle", 15, 3000);
        String pedido = requireLength(req.pedido(), "pedido del consumidor", 10, 1500);

        String safeIp = cleanOptional(clientIp, 64);
        enforceRateLimit(safeIp == null ? "unknown" : safeIp);

        UUID userId = parseOptionalUserId(optionalUser);
        Instant now = clock.instant();
        LocalDate limaToday = LocalDate.now(clock);
        LocalDate deadline = addBusinessDays(limaToday, BUSINESS_DAYS_LIMIT);

        Long seqVal = jdbc.queryForObject("select nextval('public.libro_reclamaciones_seq')", Long.class);
        long num = seqVal == null ? 1L : seqVal;
        String codigoHoja = "LR-" + limaToday.getYear() + "-" + String.format("%06d", num);

        UUID insertedId = jdbc.queryForObject("""
                insert into public.libro_reclamaciones (
                    codigo_hoja, id_usuario, fecha_registro, fecha_limite_respuesta,
                    consumidor_nombres, tipo_documento, numero_documento, domicilio, telefono, correo,
                    es_menor, padre_tutor, bien_contratado, monto_reclamado, codigo_reserva, descripcion_bien,
                    tipo_hoja, detalle, pedido, estado, ip_origen, created_at
                ) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'RECIBIDO', ?, ?)
                returning id_hoja
                """,
                UUID.class,
                codigoHoja,
                userId,
                Timestamp.from(now),
                Date.valueOf(deadline),
                nombres,
                tipoDoc,
                numDoc,
                domicilio,
                telefono,
                correo,
                esMenor,
                padreTutor,
                bienContratado,
                monto,
                codigoReserva,
                descripcionBien,
                tipoHoja,
                detalle,
                pedido,
                safeIp,
                Timestamp.from(now));

        return findById(insertedId).orElseThrow();
    }

    public List<ClaimReceiptDto> listMyClaims(AuthUserDto user) {
        requireSchemaReady();
        if (user == null || user.id() == null || user.id().isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Debes iniciar sesión para ver tus hojas registradas.");
        }
        UUID userId;
        try {
            userId = UUID.fromString(user.id().trim());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Sesión de usuario inválida.");
        }
        return jdbc.query("""
                select id_hoja, codigo_hoja, fecha_registro, fecha_limite_respuesta,
                       consumidor_nombres, tipo_documento, numero_documento, domicilio, telefono, correo,
                       es_menor, padre_tutor, bien_contratado, monto_reclamado, codigo_reserva, descripcion_bien,
                       tipo_hoja, detalle, pedido, estado, respuesta_proveedor, respondido_en
                from public.libro_reclamaciones
                where id_usuario = ?
                order by fecha_registro desc
                limit 30
                """, rowMapper(), userId);
    }

    static LocalDate addBusinessDays(LocalDate start, int businessDays) {
        LocalDate current = start;
        int added = 0;
        while (added < businessDays) {
            current = current.plusDays(1);
            DayOfWeek dow = current.getDayOfWeek();
            if (dow != DayOfWeek.SATURDAY && dow != DayOfWeek.SUNDAY) {
                added++;
            }
        }
        return current;
    }

    private void enforceRateLimit(String key) {
        Instant now = clock.instant();
        Instant cutoff = now.minusSeconds(RATE_WINDOW_SECONDS);
        Deque<Instant> bucket = ipBuckets.computeIfAbsent(key, k -> new ConcurrentLinkedDeque<>());
        synchronized (bucket) {
            while (!bucket.isEmpty() && bucket.peekFirst().isBefore(cutoff)) {
                bucket.pollFirst();
            }
            if (bucket.size() >= MAX_IP_SUBMISSIONS_WINDOW) {
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Has enviado varias hojas de reclamación seguidas. Espera unos minutos e intenta nuevamente.");
            }
            bucket.addLast(now);
        }
    }

    private java.util.Optional<ClaimReceiptDto> findById(UUID id) {
        return jdbc.query("""
                select id_hoja, codigo_hoja, fecha_registro, fecha_limite_respuesta,
                       consumidor_nombres, tipo_documento, numero_documento, domicilio, telefono, correo,
                       es_menor, padre_tutor, bien_contratado, monto_reclamado, codigo_reserva, descripcion_bien,
                       tipo_hoja, detalle, pedido, estado, respuesta_proveedor, respondido_en
                from public.libro_reclamaciones
                where id_hoja = ?
                """, rowMapper(), id).stream().findFirst();
    }

    private static org.springframework.jdbc.core.RowMapper<ClaimReceiptDto> rowMapper() {
        return (rs, n) -> new ClaimReceiptDto(
                rs.getObject("id_hoja", UUID.class).toString(),
                rs.getString("codigo_hoja"),
                rs.getTimestamp("fecha_registro").toInstant().toString(),
                rs.getObject("fecha_limite_respuesta", LocalDate.class).toString(),
                rs.getString("consumidor_nombres"),
                rs.getString("tipo_documento"),
                rs.getString("numero_documento"),
                rs.getString("domicilio"),
                rs.getString("telefono"),
                rs.getString("correo"),
                rs.getBoolean("es_menor"),
                rs.getString("padre_tutor"),
                rs.getString("bien_contratado"),
                rs.getBigDecimal("monto_reclamado"),
                rs.getString("codigo_reserva"),
                rs.getString("descripcion_bien"),
                rs.getString("tipo_hoja"),
                rs.getString("detalle"),
                rs.getString("pedido"),
                rs.getString("estado"),
                rs.getString("respuesta_proveedor"),
                rs.getTimestamp("respondido_en") == null ? null : rs.getTimestamp("respondido_en").toInstant().toString());
    }

    private static UUID parseOptionalUserId(AuthUserDto user) {
        if (user == null || user.id() == null || user.id().isBlank()) return null;
        try {
            return UUID.fromString(user.id().trim());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String requireLength(String raw, String field, int min, int max) {
        String clean = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (clean.length() < min) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Ingresa un " + field + " válido (mínimo " + min + " caracteres).");
        }
        if (clean.length() > max) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "El campo " + field + " supera el máximo de " + max + " caracteres.");
        }
        return clean;
    }

    private static String normalizeEnum(String raw, String field, List<String> allowed) {
        String clean = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(clean)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valor inválido para " + field + ".");
        }
        return clean;
    }

    private static String validateDocumentNumber(String type, String raw) {
        String clean = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        boolean ok = switch (type) {
            case "DNI" -> clean.matches("^\\d{8}$");
            case "RUC" -> clean.matches("^(10|15|17|20)\\d{9}$");
            case "CE", "PASAPORTE" -> clean.matches("^[A-Z0-9-]{6,16}$");
            default -> false;
        };
        if (!ok) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "El número de " + type + " no tiene un formato válido.");
        }
        return clean;
    }

    private static String validatePhone(String raw) {
        String clean = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        String digits = clean.replaceAll("\\D", "");
        if (digits.length() < 7 || digits.length() > 15 || clean.length() > 24) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ingresa un teléfono de contacto válido.");
        }
        return clean;
    }

    private static String validateEmail(String raw) {
        String clean = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (clean.length() > 160 || !EMAIL_PATTERN.matcher(clean).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ingresa un correo electrónico válido.");
        }
        return clean;
    }

    private static BigDecimal validateAmount(BigDecimal amount) {
        if (amount == null) return null;
        if (amount.compareTo(BigDecimal.ZERO) < 0 || amount.compareTo(new BigDecimal("100000")) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El monto reclamado está fuera del rango permitido.");
        }
        return amount;
    }

    private static String cleanOptional(String raw, int max) {
        if (raw == null) return null;
        String clean = raw.trim();
        if (clean.isEmpty()) return null;
        return clean.length() > max ? clean.substring(0, max) : clean;
    }
}
