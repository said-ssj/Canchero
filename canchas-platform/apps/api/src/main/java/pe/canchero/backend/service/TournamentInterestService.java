package pe.canchero.backend.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Pattern;

/** Lista de interés para torneos ("Próximamente") con lista blanca de deportes e idempotencia. */
@Service
public class TournamentInterestService extends JdbcSupport {

    private static final int MAX_IP_SUBMISSIONS_WINDOW = 5;
    private static final long RATE_WINDOW_SECONDS = 15 * 60L;
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]{2,}$");

    private static final Map<String, String> ALLOWED_SPORTS = Map.ofEntries(
            Map.entry("futbol 5", "Fútbol 5"),
            Map.entry("f5", "Fútbol 5"),
            Map.entry("futbol 6", "Fútbol 6"),
            Map.entry("f6", "Fútbol 6"),
            Map.entry("futbol 7", "Fútbol 7"),
            Map.entry("f7", "Fútbol 7"),
            Map.entry("futbol 8", "Fútbol 8"),
            Map.entry("f8", "Fútbol 8"),
            Map.entry("futbol 9", "Fútbol 9"),
            Map.entry("f9", "Fútbol 9"),
            Map.entry("futbol 11", "Fútbol 11"),
            Map.entry("f11", "Fútbol 11"),
            Map.entry("voley", "Vóley"),
            Map.entry("basquet", "Básquet"),
            Map.entry("basket", "Básquet"),
            Map.entry("padel", "Pádel"),
            Map.entry("tenis", "Tenis"),
            Map.entry("otro", "Otro"));

    public record CreateInterestRequest(String correo, String deporte) {}

    public record CreateInterestResponse(
            boolean registered,
            boolean alreadyRegistered,
            String deporte,
            String message) {}

    private final Clock clock;
    private final Map<String, Deque<Instant>> ipBuckets = new ConcurrentHashMap<>();

    @Autowired
    public TournamentInterestService(JdbcTemplate jdbc) {
        this(jdbc, Clock.system(LIMA_ZONE));
    }

    TournamentInterestService(JdbcTemplate jdbc, Clock clock) {
        super(jdbc);
        this.clock = clock == null ? Clock.system(LIMA_ZONE) : clock;
    }

    public CreateInterestResponse register(
            CreateInterestRequest request, AuthUserDto authUser, String clientIp) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completa tu correo y deporte de interés.");
        }

        enforceRateLimit(clientIp);

        String correo = request.correo() == null ? "" : request.correo().trim();
        if (correo.isEmpty() || correo.length() > 160 || !EMAIL_PATTERN.matcher(correo).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ingresa un correo electrónico válido.");
        }
        String correoNormalizado = correo.toLowerCase(Locale.ROOT);

        String canonicalSport = resolveAllowedSport(request.deporte());
        if (canonicalSport == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un deporte válido de la lista.");
        }

        UUID userId = null;
        if (authUser != null && authUser.id() != null && !authUser.id().isBlank()) {
            try {
                userId = UUID.fromString(authUser.id().trim());
            } catch (IllegalArgumentException ignored) {
                userId = null;
            }
        }

        int inserted = jdbc.update("""
                        INSERT INTO public.torneo_interes (correo, correo_normalizado, deporte, id_usuario)
                        VALUES (?, ?, ?, ?)
                        ON CONFLICT (correo_normalizado, deporte) DO NOTHING
                        """,
                correo,
                correoNormalizado,
                canonicalSport,
                userId);

        if (inserted == 0) {
            return new CreateInterestResponse(
                    true,
                    true,
                    canonicalSport,
                    "Ya registramos tu interés para torneos de " + canonicalSport + ". Te avisaremos al lanzamiento.");
        }

        return new CreateInterestResponse(
                true,
                false,
                canonicalSport,
                "¡Listo! Te avisaremos apenas abramos torneos de " + canonicalSport + ".");
    }

    private void enforceRateLimit(String rawIp) {
        String key = (rawIp == null || rawIp.isBlank()) ? "unknown" : rawIp.trim();
        Deque<Instant> bucket = ipBuckets.computeIfAbsent(key, ignored -> new ConcurrentLinkedDeque<>());
        Instant now = clock.instant();
        Instant cutoff = now.minusSeconds(RATE_WINDOW_SECONDS);

        synchronized (bucket) {
            while (!bucket.isEmpty() && bucket.peekFirst().isBefore(cutoff)) {
                bucket.pollFirst();
            }
            if (bucket.size() >= MAX_IP_SUBMISSIONS_WINDOW) {
                throw new ResponseStatusException(
                        HttpStatus.TOO_MANY_REQUESTS,
                        "Demasiadas solicitudes seguidas. Intenta nuevamente en unos minutos.");
            }
            bucket.addLast(now);
        }
    }

    private static String resolveAllowedSport(String raw) {
        if (raw == null) return null;
        String clean = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .toLowerCase(Locale.ROOT)
                .replace('-', ' ')
                .replaceAll("\\s+", " ")
                .trim();
        return ALLOWED_SPORTS.get(clean);
    }
}
