import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { AuthService } from '../auth/auth.service';
import { authGuard, sessionGuard } from './auth.guard';
import { routes } from '../../app.routes';

describe('Admin authentication guard', () => {
  it('usa el control de sesión en pagos e historial y reserva el control de dueño para admin', () => {
    const main = routes.find((route) => route.path === '');
    for (const path of ['pago/tarjeta', 'historial-pagos', 'notificaciones', 'registrar-sede']) {
      expect(main?.children?.find((route) => route.path === path)?.canActivate).toContain(
        sessionGuard,
      );
    }
    expect(routes.find((route) => route.path === 'admin')?.canActivate).toContain(authGuard);
  });
  it('permite que un jugador autenticado llegue al formulario de tarjeta sin permisos de dueño', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            validateSession: async () => true,
            isOwner: () => false,
            currentUser: () => ({ rol: 'cliente' }),
          },
        },
      ],
    });
    const result = await TestBed.runInInjectionContext(() =>
      sessionGuard({} as any, { url: '/pago/tarjeta?checkout=example' } as any),
    );
    expect(result).toBe(true);
    const admin = await TestBed.runInInjectionContext(() => authGuard({} as any, {} as any));
    expect(TestBed.inject(Router).serializeUrl(admin as any)).toBe('/');
  });
  it('conserva la ruta de pago al solicitar una sesión válida', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            validateSession: async () => false,
          },
        },
      ],
    });
    const result = await TestBed.runInInjectionContext(() =>
      sessionGuard({} as any, { url: '/pago/tarjeta?checkout=example' } as any),
    );
    expect(TestBed.inject(Router).serializeUrl(result as any)).toContain('/login?returnUrl=');
  });
  it('redirige al dueño pendiente al estado de verificación, sin abrir el panel', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            validateSession: async () => true,
            isOwner: () => false,
            currentUser: () => ({ rol: 'cliente', verificacionDuenoRequerida: true }),
          },
        },
      ],
    });
    const result = await TestBed.runInInjectionContext(() => authGuard({} as any, {} as any));
    expect(TestBed.inject(Router).serializeUrl(result as any)).toBe('/registrar-sede');
  });
  it('waits for server validation without a 500ms bypass', async () => {
    let complete!: () => void;
    let validated = false;
    const validation = new Promise<boolean>((resolve) => {
      complete = () => {
        validated = true;
        resolve(true);
      };
    });
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            validateSession: () => validation,
            isOwner: () => validated,
            isSuperAdmin: () => false,
            currentUser: () => null,
          },
        },
      ],
    });
    const guard = TestBed.runInInjectionContext(() => authGuard({} as any, {} as any));
    complete();
    expect(await guard).toBe(true);
  });

  it('redirects to login when the server cannot validate the session', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            validateSession: async () => false,
            isOwner: () => false,
            isSuperAdmin: () => false,
            currentUser: () => null,
          },
        },
      ],
    });
    const result = await TestBed.runInInjectionContext(() => authGuard({} as any, {} as any));
    expect(TestBed.inject(Router).serializeUrl(result as any)).toBe('/login');
  });

  it('does not allow an authenticated player into the owner panel', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            validateSession: async () => true,
            isOwner: () => false,
            isSuperAdmin: () => false,
            currentUser: () => ({ rol: 'cliente' }),
          },
        },
      ],
    });
    const result = await TestBed.runInInjectionContext(() => authGuard({} as any, {} as any));
    expect(TestBed.inject(Router).serializeUrl(result as any)).toBe('/');
  });

  it('keeps superadmins out of the owner panel', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            validateSession: async () => true,
            isOwner: () => true,
            isSuperAdmin: () => true,
            currentUser: () => ({ rol: 'superadmin' }),
          },
        },
      ],
    });
    const result = await TestBed.runInInjectionContext(() => authGuard({} as any, {} as any));
    expect(TestBed.inject(Router).serializeUrl(result as any)).toBe('/');
  });
});
