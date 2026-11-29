import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '@core/auth/auth.service';
import {
  ALL_ALERT_TYPES,
  VenueAlertsService,
  type AlertsSummaryResponse,
} from './venue-alerts.service';

const emptySummary: AlertsSummaryResponse = {
  subscriptions: [],
  availabilityWatches: [],
  notifications: [],
  unreadCount: 0,
  todayCount: 0,
  dailyLimit: 8,
  channels: {
    inApp: true,
    email: false,
    whatsapp: false,
    dailyLimitPerUser: 8,
    groupingWindowMinutes: 60,
  },
};

describe('VenueAlertsService (Fase 8)', () => {
  function setup(initialUser: { id: string } | null = { id: 'user-1' }) {
    const user = signal<{ id: string } | null>(initialUser);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideNoopAnimations(),
        provideRouter([]),
        { provide: AuthService, useValue: { user } },
      ],
    });
    const service = TestBed.inject(VenueAlertsService);
    const http = TestBed.inject(HttpTestingController);
    const router = TestBed.inject(Router);
    TestBed.tick();
    return { service, http, router, user };
  }

  it('exige iniciar sesión al activar campanita o alertas y redirige a /login', async () => {
    const { service, http, router } = setup(null);
    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);

    const outcome = await service.toggleVenueBell({ id: '10', nombre: 'Sede Norte' });
    expect(outcome).toBe('login_required');
    expect(navSpy).toHaveBeenCalledWith(['/login'], expect.any(Object));
    http.expectNone((r) => r.url.includes('/me/alerts'));
    http.verify();
  });

  it('aplica actualización optimista en toggleVenueBell y revierte si el servidor falla', async () => {
    const { service, http } = setup({ id: 'user-1' });
    http.expectOne((r) => r.url.endsWith('/me/alerts/summary')).flush(emptySummary);
    await Promise.resolve();

    const togglePromise = service.toggleVenueBell({
      id: '10',
      nombre: 'Complejo Norte',
      distrito: 'Los Olivos',
    });

    // Estado optimista inmediato antes de recibir respuesta HTTP
    expect(service.isVenueSubscribed('10')).toBe(true);
    expect(service.subscriptionFor('10')?.tipos).toEqual([...ALL_ALERT_TYPES]);

    http
      .expectOne((r) => r.method === 'PUT' && r.url.endsWith('/me/alerts/subscriptions/10'))
      .flush({}, { status: 500, statusText: 'Server Error' });

    expect(await togglePromise).toBe('error');
    expect(service.isVenueSubscribed('10')).toBe(false);
    http.verify();
  });

  it('limpia suscripciones, alertas y bandeja al cambiar o cerrar sesión', async () => {
    const { service, http, user } = setup({ id: 'user-1' });
    http
      .expectOne((r) => r.url.endsWith('/me/alerts/summary'))
      .flush({
        ...emptySummary,
        unreadCount: 2,
        subscriptions: [
          {
            id: 'sub-1',
            sedeId: 10,
            sedeNombre: 'Sede Norte',
            distrito: 'Los Olivos',
            ciudad: 'Lima',
            tipos: ['disponibilidad', 'promociones'],
            canal: 'in_app',
            activa: true,
          },
        ],
      });
    await Promise.resolve();

    expect(service.isVenueSubscribed('10')).toBe(true);
    expect(service.unreadCount()).toBe(2);

    user.set(null);
    TestBed.tick();

    expect(service.isVenueSubscribed('10')).toBe(false);
    expect(service.unreadCount()).toBe(0);
    expect(service.subscriptions().size).toBe(0);
    http.verify();
  });

  it('permite crear alertas de disponibilidad y marcar notificaciones como leídas', async () => {
    const { service, http } = setup({ id: 'user-1' });
    http
      .expectOne((r) => r.url.endsWith('/me/alerts/summary'))
      .flush({
        ...emptySummary,
        unreadCount: 1,
        notifications: [
          {
            id: 'notif-1',
            sedeId: 10,
            sedeNombre: 'Sede Norte',
            tipo: 'disponibilidad',
            canal: 'in_app',
            titulo: 'Cancha libre',
            mensaje: 'Se liberó 19:00 - 20:00',
            eventosAgrupados: 1,
            leida: false,
            createdAt: '2026-11-25T20:00:00Z',
          },
        ],
      });
    await Promise.resolve();

    const createPromise = service.createAvailabilityWatch({
      distrito: 'Miraflores',
      deporte: 'Fútbol 7',
      fecha: '2026-11-28',
      horaInicio: '18:00',
      horaFin: '21:00',
    });
    http
      .expectOne((r) => r.method === 'POST' && r.url.endsWith('/me/alerts/availability'))
      .flush({
        id: 'watch-1',
        sedeId: null,
        distrito: 'Miraflores',
        deporte: 'Fútbol 7',
        fecha: '2026-11-28',
        horaInicio: '18:00',
        horaFin: '21:00',
        canal: 'in_app',
        activa: true,
      });
    const created = await createPromise;
    expect(created.id).toBe('watch-1');
    expect(service.availabilityWatches()).toHaveLength(1);

    const readPromise = service.markNotificationRead('notif-1');
    expect(service.unreadCount()).toBe(0);
    http
      .expectOne(
        (r) => r.method === 'PATCH' && r.url.endsWith('/me/alerts/notifications/notif-1/read'),
      )
      .flush(null);
    await readPromise;
    http.verify();
  });
});
