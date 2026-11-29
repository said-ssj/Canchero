import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from '@core/auth/auth.service';

export const superadminGuard: CanActivateFn = async () => {
  const auth = inject(AuthService),
    router = inject(Router);
  await auth.ready;
  if (!auth.isLoggedIn()) return router.createUrlTree(['/login']);
  return auth.isSuperAdmin() || router.createUrlTree(['/admin/sedes']);
};

export const adminHomeGuard: CanActivateFn = async () => {
  const auth = inject(AuthService),
    router = inject(Router);
  await auth.ready;
  return router.createUrlTree([auth.isSuperAdmin() ? '/admin/dashboard' : '/admin/sedes']);
};
