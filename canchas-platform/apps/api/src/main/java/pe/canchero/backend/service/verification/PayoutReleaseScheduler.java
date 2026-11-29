package pe.canchero.backend.service.verification;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Marca como disponibles los saldos contables que cumplieron su plazo; no ejecuta transferencias
 * sin reclamos abiertos y con sede verificada.
 */
@Component
public class PayoutReleaseScheduler {

    private final PayoutProtectionService payoutProtectionService;

    public PayoutReleaseScheduler(PayoutProtectionService payoutProtectionService) {
        this.payoutProtectionService = payoutProtectionService;
    }

    @Scheduled(fixedDelay = 3_600_000L, initialDelay = 180_000L)
    public void releaseMatured() {
        payoutProtectionService.releaseMaturedPayouts();
    }
}
