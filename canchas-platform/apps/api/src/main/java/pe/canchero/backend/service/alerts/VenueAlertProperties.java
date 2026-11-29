package pe.canchero.backend.service.alerts;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuración de notificaciones, canales activos y reglas anti-spam (Fase 8).
 */
@Component
public class VenueAlertProperties {

    private final int dailyLimitPerUser;
    private final int groupingWindowMinutes;
    private final int maxAvailabilityWatchesPerUser;
    private final boolean emailEnabled;
    private final boolean whatsappEnabled;

    @Autowired
    public VenueAlertProperties(
            @Value("${ALERTS_DAILY_LIMIT_PER_USER:8}") int dailyLimitPerUser,
            @Value("${ALERTS_GROUPING_WINDOW_MINUTES:60}") int groupingWindowMinutes,
            @Value("${ALERTS_MAX_AVAILABILITY_WATCHES:15}") int maxAvailabilityWatchesPerUser,
            @Value("${ALERTS_EMAIL_ENABLED:false}") boolean emailEnabled,
            @Value("${ALERTS_WHATSAPP_ENABLED:false}") boolean whatsappEnabled) {
        this.dailyLimitPerUser = Math.max(1, Math.min(dailyLimitPerUser, 50));
        this.groupingWindowMinutes = Math.max(1, Math.min(groupingWindowMinutes, 1440));
        this.maxAvailabilityWatchesPerUser = Math.max(1, Math.min(maxAvailabilityWatchesPerUser, 100));
        this.emailEnabled = emailEnabled;
        this.whatsappEnabled = whatsappEnabled;
    }

    public static VenueAlertProperties defaultsForTests() {
        return new VenueAlertProperties(8, 60, 15, false, false);
    }

    public int dailyLimitPerUser() {
        return dailyLimitPerUser;
    }

    public int groupingWindowMinutes() {
        return groupingWindowMinutes;
    }

    public int maxAvailabilityWatchesPerUser() {
        return maxAvailabilityWatchesPerUser;
    }

    public boolean emailEnabled() {
        return emailEnabled;
    }

    public boolean whatsappEnabled() {
        return whatsappEnabled;
    }
}
