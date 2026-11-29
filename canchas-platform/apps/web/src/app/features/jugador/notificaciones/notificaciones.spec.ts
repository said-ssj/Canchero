import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import {
  ALL_ALERT_TYPES,
  type AlertsSummaryResponse,
  VenueAlertsService,
} from '@core/services/venue-alerts.service';
import { DatabaseService } from '@core/supabase/database.service';
import { NotificacionesPage } from './notificaciones';

describe('NotificacionesPage (Fase 8)', () => {
  it('renderiza bandeja, campanitas activables por tipo, alertas de disponibilidad y canales reales', () => {
    const saveVenueSubscription = vi.fn().mockResolvedValue(null);
    const markAllRead = vi.fn().mockResolvedValue(undefined);
    const markNotificationRead = vi.fn().mockResolvedValue(undefined);

    const mockAlerts: Partial<VenueAlertsService> = {
      subscriptions: signal(
        new Map([
          [
            '10',
            {
              id: 'sub-1',
              sedeId: 10,
              sedeNombre: 'Complejo Miraflores',
              distrito: 'Miraflores',
              ciudad: 'Lima',
              tipos: [...ALL_ALERT_TYPES],
              canal: 'in_app',
              activa: true,
            },
          ],
        ]),
      ),
      availabilityWatches: signal([
        {
          id: 'w-1',
          sedeId: 10,
          sedeNombre: 'Complejo Miraflores',
          distrito: 'Miraflores',
          deporte: 'Fútbol 7',
          fecha: '2026-11-28',
          horaInicio: '19:00',
          horaFin: '21:00',
          canal: 'in_app',
          activa: true,
        },
      ]),
      notifications: signal([
        {
          id: 'n-1',
          sedeId: 10,
          sedeNombre: 'Complejo Miraflores',
          tipo: 'promociones',
          canal: 'in_app',
          titulo: 'Nueva tarifa promocional (2 avisos)',
          mensaje: 'Bajó de precio',
          enlace: '/sedes/10',
          eventosAgrupados: 2,
          leida: false,
          createdAt: '2026-11-25T18:00:00Z',
        },
      ]),
      unreadCount: signal(1),
      todayCount: signal(1),
      dailyLimit: signal(8),
      channels: signal<AlertsSummaryResponse['channels']>({
        inApp: true,
        email: false,
        whatsapp: false,
        dailyLimitPerUser: 8,
        groupingWindowMinutes: 60,
      }),
      loading: signal(false),
      error: signal(''),
      saveVenueSubscription,
      markAllRead,
      markNotificationRead,
      toggleAvailabilityWatch: vi.fn(),
      deleteAvailabilityWatch: vi.fn(),
      removeVenueSubscription: vi.fn(),
      loadSummary: vi.fn(),
    };

    TestBed.configureTestingModule({
      imports: [NotificacionesPage],
      providers: [
        provideRouter([]),
        provideNoopAnimations(),
        { provide: VenueAlertsService, useValue: mockAlerts },
        { provide: DatabaseService, useValue: { getVenuesPublicos: () => [] } },
      ],
    });

    const fixture: ComponentFixture<NotificacionesPage> =
      TestBed.createComponent(NotificacionesPage);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Mis notificaciones');
    expect(text).toContain('En la app · Activo');
    expect(text).toContain('WhatsApp · Próximamente');
    expect(text).toContain('1 de 8 avisos hoy');
    expect(text).toContain('2 avisos agrupados');
  });
});
