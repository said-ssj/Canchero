import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from '@core/auth/auth.service';

/** Acceso de usuarios autenticados, sin exigir permisos de administración. */
export const sessionGuard: CanActivateFn = async (_route, state) => {
  const auth = inject(AuthService),
    router = inject(Router);
  try {
    if (await auth.validateSession()) return true;
  } catch {
    /* El login permite reintentar sin confundir la sesión con un rol. */
  }
  return router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
};

export const authGuard: CanActivateFn = async () => {
  const authService = inject(AuthService);
  const router = inject(Router);

  try {
    if (!(await authService.validateSession())) return router.createUrlTree(['/login']);
  } catch {
    return router.createUrlTree(['/login']);
  }

  if (authService.isOwner() && !authService.isSuperAdmin()) {
    return true;
  }

  if (authService.currentUser()?.verificacionDuenoRequerida) {
    return router.createUrlTree(['/registrar-sede']);
  }

  // Si no es dueño o no está autenticado, denegar acceso a Administración
  return authService.currentUser() ? router.createUrlTree(['/']) : router.createUrlTree(['/login']);
};
