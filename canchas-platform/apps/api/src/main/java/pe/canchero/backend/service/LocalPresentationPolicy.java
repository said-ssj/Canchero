package pe.canchero.backend.service;

import java.util.Set;
import org.springframework.core.env.Environment;

/** Opciones privadas de presentación; nunca confieren roles en la base de datos. */
final class LocalPresentationPolicy {
    private LocalPresentationPolicy() {}

    static boolean catalogEnabled(Environment environment) {
        boolean requested = environment.getProperty("CANCHERO_LOCAL_CATALOG_PREVIEW", Boolean.class, false);
        boolean local = Set.of("development", "test").contains(environment.getProperty("APP_ENVIRONMENT", "production"))
                && Set.of("127.0.0.1", "::1").contains(environment.getProperty("server.address", ""))
                && !environment.getProperty("VERCEL", "").equals("1")
                && !environment.getProperty("RENDER", "").equals("true");
        if (requested && !local) throw new IllegalStateException("La vista previa requiere entorno local y API ligada a loopback.");
        return requested;
    }

    static boolean ownersEnabled(Environment environment) {
        boolean enabled = environment.getProperty("CANCHERO_LOCAL_OWNER_PREVIEW", Boolean.class, false);
        if (!enabled) return false;
        if (!catalogEnabled(environment)) throw new IllegalStateException("El acceso de presentación requiere vista previa local.");
        return true;
    }
}
