import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '@core/auth/auth.service';
import { ThemeService } from '@core/theme/theme.service';
import { VenueAlertsService } from '@core/services/venue-alerts.service';
import { Navbar } from './navbar';

describe('Navbar usa permisos y no nombres para mostrar el panel', () => {
  async function setup(
    authorized: boolean,
    verificacionDuenoRequerida = false,
    superadmin = false,
  ) {
    const user = signal({
      id: 'test-user',
      nombre: 'Dueño Administrador',
      correo: 'dueno-admin@example.test',
      rol: superadmin ? 'superadmin' : authorized ? 'dueno' : 'cliente',
      verificacionDuenoRequerida,
    });
    TestBed.configureTestingModule({
      imports: [Navbar],
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            user,
            playerProfile: signal(null),
            isOwner: () => authorized,
            isSuperAdmin: () => superadmin,
            loadPlayerProfile: vi.fn(() => of(null)),
          },
        },
        { provide: VenueAlertsService, useValue: { unreadCount: signal(0) } },
        { provide: ThemeService, useValue: { mode: signal('dark') } },
      ],
    });
    TestBed.overrideComponent(Navbar, { set: { template: '', styles: [], imports: [] } });
    await TestBed.compileComponents();
    return TestBed.createComponent(Navbar).componentInstance as any;
  }
  it('no muestra administración a un jugador aunque su nombre o correo contengan dueño o admin', async () => {
    const navbar = await setup(false);
    expect(navbar.isOwner()).toBe(false);
    expect(navbar.menuItems().some((item: any) => item.route === '/admin')).toBe(false);
  });
  it('conserva el panel para una cuenta autorizada', async () => {
    const navbar = await setup(true);
    expect(navbar.isOwner()).toBe(true);
    expect(navbar.menuItems().some((item: any) => item.route === '/admin')).toBe(true);
  });
  it('abre la consola de plataforma para superadmin y conserva el panel de sedes para dueños', async () => {
    const navbar = await setup(true, false, true);
    expect(navbar.menuItems().some((item: any) => item.route === '/superadmin/dashboard')).toBe(
      true,
    );
    expect(navbar.menuItems().some((item: any) => item.route === '/admin')).toBe(false);
  });
  it('explica la verificación pendiente y ofrece su trámite sin conceder administración', async () => {
    const navbar = await setup(false, true);
    expect(navbar.roleLabel()).toBe('Dueño · verificación requerida');
    expect(navbar.menuItems().some((item: any) => item.route === '/admin')).toBe(false);
    expect(navbar.menuItems().some((item: any) => item.route === '/registrar-sede')).toBe(true);
  });
});
