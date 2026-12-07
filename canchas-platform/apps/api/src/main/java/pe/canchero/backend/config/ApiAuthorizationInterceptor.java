package pe.canchero.backend.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import pe.canchero.backend.service.AuthTokenService;
import pe.canchero.backend.service.Roles;
import pe.canchero.backend.service.AuthService;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.io.IOException;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import pe.canchero.backend.service.PlatformAdminService;

@Component
public class ApiAuthorizationInterceptor implements HandlerInterceptor {

    private final AuthTokenService authTokenService;
    private final AuthService data;
    private final PlatformAdminService platformAdmin;

    @Autowired
    public ApiAuthorizationInterceptor(AuthTokenService authTokenService, AuthService data, PlatformAdminService platformAdmin) {
        this.authTokenService = authTokenService;
        this.data = data;
        this.platformAdmin = platformAdmin;
    }

    public ApiAuthorizationInterceptor(AuthTokenService authTokenService, AuthService data) {
        this(authTokenService, data, null);
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        if (platformAdmin == null || !request.getRequestURI().startsWith("/api/")
                || "GET".equalsIgnoreCase(request.getMethod()) || "OPTIONS".equalsIgnoreCase(request.getMethod())) return;
        Object raw = request.getAttribute("auth.user");
        if (raw instanceof AuthUserDto actor) {
            platformAdmin.recordMutation(actor, request.getMethod(), request.getRequestURI(), response.getStatus());
        }
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String method = request.getMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            return true;
        }

        String path = request.getRequestURI();
        if (!path.startsWith("/api/") || isPublicEndpoint(path, method)) {
            // Los perfiles públicos también respetan bloqueos cuando hay una sesión identificada.
            if(path.startsWith("/api/community/") && request.getHeader("Authorization")!=null)
                request.setAttribute("auth.user",currentUser(request));
            if (("/api/claims".equals(path) || "/api/tournaments/interest".equals(path))
                    && request.getHeader("Authorization") != null) {
                try {
                    request.setAttribute("auth.user", currentUser(request));
                } catch (RuntimeException ignored) {
                    // Un token expirado no debe impedir presentar una hoja legal o registrar interés en torneos.
                }
            }
            return true;
        }

        AuthUserDto user = currentUser(request);
        if (requiresPanelRole(path, method) && !Roles.isOwnerOrAdmin(user.rol()) && !data.hasStaffAssignment(user)) {
            writeError(response, HttpStatus.FORBIDDEN, "No tienes permisos para realizar esta operación");
            return false;
        }

        request.setAttribute("auth.user", user);
        return true;
    }

    private boolean isPublicEndpoint(String path, String method) {
        if ("GET".equalsIgnoreCase(method) && path.matches("^/api/public-images/[0-9a-fA-F-]{36}$")) return true;
        // El proveedor no tiene una sesion Canchero; el receptor valida HMAC antes de guardar.
        if ("POST".equalsIgnoreCase(method) && "/api/payments/mercadopago/webhook".equals(path)) return true;
        if ("GET".equalsIgnoreCase(method) && "/api/payments/mercadopago/capabilities".equals(path)) return true;

        if ("POST".equalsIgnoreCase(method) && "/api/auth/google".equals(path))
            return true;
        if (path.startsWith("/api/auth/login") || path.startsWith("/api/auth/register")
                || path.startsWith("/api/auth/password/"))
            return true;
        if (path.startsWith("/api/catalog"))
            return true;
        if ("GET".equalsIgnoreCase(method) && (path.startsWith("/api/venues") || path.startsWith("/api/courts")))
            return true;
        if ("GET".equalsIgnoreCase(method) && path.startsWith("/api/bookings/pase/"))
            return true;
        if ("GET".equalsIgnoreCase(method) && path.startsWith("/api/reviews") && !path.endsWith("/eligibility"))
            return true;
        if ("GET".equalsIgnoreCase(method) && path.equals("/api/community/profiles/search")) return true;
        if ("GET".equalsIgnoreCase(method) && path.matches("^/api/community/profiles/[0-9a-fA-F-]{36}(/posts)?$"))
            return true;
        if ("GET".equalsIgnoreCase(method) && path.matches("^/api/community/venues/\\d+/owner$"))
            return true;
        // La descarga autenticada valida su firma HMAC temporal vinculada al usuario y permisos en BD.
        if ("GET".equalsIgnoreCase(method) && path.matches("^/api/files/[0-9a-fA-F-]{36}/content$"))
            return true;
        if ("POST".equalsIgnoreCase(method) && "/api/claims".equals(path))
            return true;
        if ("POST".equalsIgnoreCase(method) && "/api/tournaments/interest".equals(path))
            return true;
        if ("GET".equalsIgnoreCase(method) && (path.equals("/api/terms") || path.startsWith("/api/terms/document/")))
            return true;
        if ("GET".equalsIgnoreCase(method) && path.equals("/api/platform/theme"))
            return true;
        return false;
    }

    private boolean requiresPanelRole(String path, String method) {
        if (path.startsWith("/api/cash"))
            return true;
        if (path.startsWith("/api/pos"))
            return true;
        if (path.startsWith("/api/cajas"))
            return true;
        if (path.startsWith("/api/sesiones-caja"))
            return true;
        if (path.startsWith("/api/movimientos-caja"))
            return true;
        if (path.startsWith("/api/ventas"))
            return true;
        if (path.startsWith("/api/productos"))
            return true;
        if ("GET".equalsIgnoreCase(method) && path.matches("^/api/pagos-reserva/reserva/\\d+$")) {
            return false;
        }
        if (path.startsWith("/api/pagos-reserva"))
            return true;
        if (path.startsWith("/api/venues") && !"GET".equalsIgnoreCase(method))
            return true;
        if ("POST".equalsIgnoreCase(method) && path.matches("^/api/courts/\\d+/quote$")) {
            return false;
        }
        if (path.startsWith("/api/courts") && !"GET".equalsIgnoreCase(method))
            return true;
        if (path.startsWith("/api/users"))
            return true;
        if (path.startsWith("/api/staff"))
            return true;
        if (path.startsWith("/api/storage"))
            return true;
        if ("PATCH".equalsIgnoreCase(method) && path.matches("^/api/bookings/\\d+/cancel$")) {
            return false;
        }
        return path.startsWith("/api/bookings") && !"GET".equalsIgnoreCase(method) && !"POST".equalsIgnoreCase(method);
    }

    private AuthUserDto currentUser(HttpServletRequest request) throws IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization == null || !authorization.startsWith("Bearer ")) {
            throwUnauthorized();
        }

        UUID userId = authTokenService.verify(authorization.substring("Bearer ".length()).trim());
        return data.currentUser(userId).orElseThrow(() -> unauthorizedException());
    }

    private void throwUnauthorized() {
        throw unauthorizedException();
    }

    private RuntimeException unauthorizedException() {
        return new org.springframework.web.server.ResponseStatusException(HttpStatus.UNAUTHORIZED,
                "Sesión inválida o expirada");
    }

    private void writeError(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"message\":\"" + message.replace("\"", "\\\"") + "\"}");
    }
}
