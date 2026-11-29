package pe.canchero.backend.service.files;

import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limiting por usuario e IP para operaciones de subida y finalización de archivos.
 */
@Component
public class FileRateLimiter {

    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final int MAX_KEYS = 10_000;
    private static final String OVERFLOW_BUCKET = "__overflow__";

    private record WindowCount(Instant start, int count) {}

    private final ConcurrentHashMap<String, WindowCount> counters = new ConcurrentHashMap<>();
    private final int maxUserPerMinute;
    private final int maxIpPerMinute;
    private final Clock clock;
    private volatile Instant lastPrune = Instant.EPOCH;

    @org.springframework.beans.factory.annotation.Autowired
    public FileRateLimiter(FileUploadProperties properties) {
        this(properties.rateLimitUserPerMinute(), properties.rateLimitIpPerMinute(), Clock.systemUTC());
    }

    public FileRateLimiter(int maxUserPerMinute, int maxIpPerMinute, Clock clock) {
        this.maxUserPerMinute = Math.max(1, maxUserPerMinute);
        this.maxIpPerMinute = Math.max(1, maxIpPerMinute);
        this.clock = clock;
    }

    public boolean tryConsume(UUID userId, String clientIp) {
        String userKey = "u:" + userId;
        String ipKey = "ip:" + (clientIp == null || clientIp.isBlank() ? "unknown" : clientIp.trim());
        boolean userOk = incrementAndCheck(userKey, maxUserPerMinute);
        boolean ipOk = incrementAndCheck(ipKey, maxIpPerMinute);
        return userOk && ipOk;
    }

    private boolean incrementAndCheck(String key, int limit) {
        Instant now = clock.instant();
        if (counters.size() >= MAX_KEYS && !counters.containsKey(key)) {
            if (now.isAfter(lastPrune.plusSeconds(30))) {
                lastPrune = now;
                counters.values().removeIf(v -> isExpired(v, now));
            }
            if (counters.size() >= MAX_KEYS) {
                key = OVERFLOW_BUCKET;
            }
        }
        WindowCount updated = counters.merge(
                key,
                new WindowCount(now, 1),
                (oldVal, newVal) -> isExpired(oldVal, now) ? newVal : new WindowCount(oldVal.start(), oldVal.count() + 1)
        );
        return updated.count() <= limit;
    }

    private static boolean isExpired(WindowCount wc, Instant now) {
        return !now.isBefore(wc.start().plus(WINDOW));
    }
}
