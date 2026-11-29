import { HttpClient } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal, untracked } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Router } from '@angular/router';
import { AuthService } from '@core/auth/auth.service';
import { environment } from '@env/environment';
import { firstValueFrom, timeout } from 'rxjs';

export type AlertTypeCode =
  'disponibilidad' | 'promociones' | 'novedades' | 'recordatorio_reserva' | 'cambios_sede';

export type AlertChannelCode = 'in_app' | 'email' | 'whatsapp';

export const ALL_ALERT_TYPES: readonly AlertTypeCode[] = [
  'disponibilidad',
  'promociones',
  'novedades',
  'recordatorio_reserva',
  'cambios_sede',
];

export const ALERT_TYPE_META: Record<
  AlertTypeCode,
  { label: string; description: string; icon: string }
> = {
  disponibilidad: {
    label: 'Aviso de disponibilidad',
    description: 'Avísame cuando se libere una cancha o horario en esta sede.',
    icon: 'event_available',
  },
  promociones: {
    label: 'Promociones y precios',
    description: 'Nuevos descuentos o bajadas de tarifa por hora.',
    icon: 'local_offer',
  },
  novedades: {
    label: 'Novedades de la sede',
    description: 'Nuevas canchas, cambios de horario de atención o torneos.',
    icon: 'campaign',
  },
  recordatorio_reserva: {
    label: 'Recordatorio de mi reserva',
    description: 'Aviso antes de tu partido confirmado en esta sede.',
    icon: 'alarm',
  },
  cambios_sede: {
    label: 'Cambios o cancelaciones',
    description: 'Reprogramaciones, mantenimiento de canchas o cancelaciones.',
    icon: 'warning_amber',
  },
};

export interface AlertChannelCapabilities {
  inApp: boolean;
  email: boolean;
  whatsapp: boolean;
  dailyLimitPerUser: number;
  groupingWindowMinutes: number;
}

export interface VenueSubscription {
  id: string;
  sedeId: number;
  sedeNombre: string;
  distrito: string;
  ciudad: string;
  tipos: AlertTypeCode[];
  canal: AlertChannelCode;
  activa: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
}

export interface AvailabilityWatch {
  id: string;
  sedeId: number | null;
  sedeNombre?: string | null;
  distrito?: string | null;
  deporte?: string | null;
  fecha: string;
  horaInicio: string;
  horaFin: string;
  canal: AlertChannelCode;
  activa: boolean;
  ultimoAvisoEn?: string | null;
  createdAt?: string | null;
}

export interface UserNotification {
  id: string;
  sedeId: number | null;
  sedeNombre?: string | null;
  tipo: AlertTypeCode;
  canal: AlertChannelCode;
  titulo: string;
  mensaje: string;
  enlace?: string | null;
  eventosAgrupados: number;
  leida: boolean;
  leidaEn?: string | null;
  createdAt: string;
  updatedAt?: string | null;
}

export interface AlertsSummaryResponse {
  subscriptions: VenueSubscription[];
  availabilityWatches: AvailabilityWatch[];
  notifications: UserNotification[];
  unreadCount: number;
  todayCount: number;
  dailyLimit: number;
  channels: AlertChannelCapabilities;
}

export interface CreateAvailabilityWatchPayload {
  sedeId?: number | null;
  distrito?: string | null;
  deporte?: string | null;
  fecha: string;
  horaInicio: string;
  horaFin: string;
  canal?: AlertChannelCode;
}

export type BellToggleOutcome = 'activated' | 'deactivated' | 'login_required' | 'error';

const DEFAULT_CHANNELS: AlertChannelCapabilities = {
  inApp: true,
  email: false,
  whatsapp: false,
  dailyLimitPerUser: 8,
  groupingWindowMinutes: 60,
};

@Injectable({ providedIn: 'root' })
export class VenueAlertsService {
  private readonly http = inject(HttpClient, { optional: true });
  private readonly auth = inject(AuthService, { optional: true });
  private readonly router = inject(Router, { optional: true });
  private readonly snackBar = inject(MatSnackBar, { optional: true });

  private readonly baseUrl = `${environment.apiUrl}/me/alerts`;
  private generation = 0;

  readonly subscriptions = signal<Map<string, VenueSubscription>>(new Map());
  readonly availabilityWatches = signal<AvailabilityWatch[]>([]);
  readonly notifications = signal<UserNotification[]>([]);
  readonly unreadCount = signal(0);
  readonly todayCount = signal(0);
  readonly dailyLimit = signal(8);
  readonly channels = signal<AlertChannelCapabilities>(DEFAULT_CHANNELS);
  readonly busyVenues = signal<Set<string>>(new Set());
  readonly loading = signal(false);
  readonly loaded = signal(false);
  readonly error = signal('');

  readonly activeSubscriptions = computed(() =>
    [...this.subscriptions().values()].filter((s) => s.activa),
  );

  readonly activeSubscriptionsCount = computed(() => this.activeSubscriptions().length);

  constructor() {
    effect(() => {
      const userId = this.currentUserId();
      untracked(() => {
        this.generation++;
        this.resetState();
        if (userId && this.http) {
          void this.loadSummary();
        }
      });
    });
  }

  private currentUserId(): string | null {
    const authAny = this.auth as unknown as {
      user?: () => { id?: string | null } | null;
      currentUser?: () => { id?: string | null } | null;
    } | null;
    return authAny?.user?.()?.id ?? authAny?.currentUser?.()?.id ?? null;
  }

  isLoggedIn(): boolean {
    return !!this.currentUserId();
  }

  subscriptionFor(venueId: string | number | null | undefined): VenueSubscription | undefined {
    if (venueId == null) return undefined;
    return this.subscriptions().get(String(venueId));
  }

  isVenueSubscribed(venueId: string | number | null | undefined): boolean {
    const sub = this.subscriptionFor(venueId);
    return !!sub && sub.activa && sub.tipos.length > 0;
  }

  isVenueBusy(venueId: string | number | null | undefined): boolean {
    if (venueId == null) return false;
    return this.busyVenues().has(String(venueId));
  }

  requireLoginOrRedirect(actionMessage: string): boolean {
    if (this.isLoggedIn()) return true;
    this.snackBar?.open(actionMessage, 'Ingresar', { duration: 3500 });
    void this.router?.navigate(['/login'], {
      queryParams: { returnUrl: this.router.url || '/' },
    });
    return false;
  }

  async loadSummary(): Promise<void> {
    const userId = this.currentUserId();
    if (!userId || !this.http) return;
    const gen = ++this.generation;
    this.loading.set(true);
    this.error.set('');
    try {
      const summary = await firstValueFrom(
        this.http.get<AlertsSummaryResponse>(`${this.baseUrl}/summary`).pipe(timeout(15000)),
      );
      if (gen !== this.generation || userId !== this.currentUserId()) return;
      this.applySummary(summary);
      this.loaded.set(true);
    } catch {
      if (gen === this.generation) {
        this.error.set('No se pudieron cargar tus notificaciones y campanitas.');
      }
    } finally {
      if (gen === this.generation) {
        this.loading.set(false);
      }
    }
  }

  async toggleVenueBell(venue: {
    id: string;
    nombre: string;
    distrito?: string;
    ciudad?: string;
  }): Promise<BellToggleOutcome> {
    if (!this.requireLoginOrRedirect('Inicia sesión para activar la campanita de esta sede.')) {
      return 'login_required';
    }
    const key = String(venue.id);
    if (this.busyVenues().has(key) || !this.http) return 'error';

    const userId = this.currentUserId()!;
    const gen = this.generation;
    const previousMap = new Map(this.subscriptions());
    const current = previousMap.get(key);
    const nextActiva = !(current?.activa && current.tipos.length > 0);
    const nextTipos: AlertTypeCode[] =
      nextActiva && (!current || current.tipos.length === 0)
        ? [...ALL_ALERT_TYPES]
        : (current?.tipos ?? [...ALL_ALERT_TYPES]);

    // Actualización optimista inmediata para respuesta instantánea en campanita y badge
    const optimisticSub: VenueSubscription = {
      id: current?.id ?? `temp-${key}`,
      sedeId: Number(venue.id) || 0,
      sedeNombre: venue.nombre,
      distrito: venue.distrito ?? current?.distrito ?? '',
      ciudad: venue.ciudad ?? current?.ciudad ?? '',
      tipos: nextTipos,
      canal: 'in_app',
      activa: nextActiva,
    };

    this.subscriptions.update((map) => {
      const copy = new Map(map);
      copy.set(key, optimisticSub);
      return copy;
    });
    this.markVenueBusy(key, true);
    this.error.set('');

    try {
      const saved = await firstValueFrom(
        this.http
          .put<VenueSubscription>(`${this.baseUrl}/subscriptions/${encodeURIComponent(key)}`, {
            activa: nextActiva,
            tipos: nextTipos,
            canal: 'in_app',
          })
          .pipe(timeout(15000)),
      );
      if (gen !== this.generation || userId !== this.currentUserId()) return 'error';
      this.subscriptions.update((map) => {
        const copy = new Map(map);
        copy.set(String(saved.sedeId || key), saved);
        return copy;
      });
      return saved.activa ? 'activated' : 'deactivated';
    } catch {
      if (gen === this.generation) {
        this.subscriptions.set(previousMap);
        this.error.set('No se pudo actualizar la campanita de la sede. Inténtalo de nuevo.');
        this.snackBar?.open('No pudimos guardar el estado de la campanita.', 'Cerrar', {
          duration: 3500,
        });
      }
      return 'error';
    } finally {
      if (gen === this.generation) {
        this.markVenueBusy(key, false);
      }
    }
  }

  async saveVenueSubscription(
    venueId: string | number,
    tipos: AlertTypeCode[],
    activa: boolean,
  ): Promise<VenueSubscription | null> {
    if (!this.requireLoginOrRedirect('Inicia sesión para configurar tus alertas.')) {
      return null;
    }
    if (!this.http) return null;
    const key = String(venueId);
    const userId = this.currentUserId()!;
    const gen = this.generation;
    const previousMap = new Map(this.subscriptions());

    const existing = previousMap.get(key);
    const effectiveActive = activa && tipos.length > 0;
    if (existing) {
      this.subscriptions.update((map) => {
        const copy = new Map(map);
        copy.set(key, { ...existing, tipos: [...tipos], activa: effectiveActive, canal: 'in_app' });
        return copy;
      });
    }
    this.markVenueBusy(key, true);

    try {
      const saved = await firstValueFrom(
        this.http
          .put<VenueSubscription>(`${this.baseUrl}/subscriptions/${encodeURIComponent(key)}`, {
            activa: effectiveActive,
            tipos,
            canal: 'in_app',
          })
          .pipe(timeout(15000)),
      );
      if (gen !== this.generation || userId !== this.currentUserId()) return null;
      this.subscriptions.update((map) => {
        const copy = new Map(map);
        copy.set(String(saved.sedeId || key), saved);
        return copy;
      });
      return saved;
    } catch {
      if (gen === this.generation) {
        this.subscriptions.set(previousMap);
        this.snackBar?.open('No se pudieron guardar los tipos de alerta.', 'Cerrar', {
          duration: 3500,
        });
      }
      return null;
    } finally {
      if (gen === this.generation) {
        this.markVenueBusy(key, false);
      }
    }
  }

  async removeVenueSubscription(venueId: string | number): Promise<boolean> {
    if (!this.isLoggedIn() || !this.http) return false;
    const key = String(venueId);
    const previousMap = new Map(this.subscriptions());
    this.subscriptions.update((map) => {
      const copy = new Map(map);
      copy.delete(key);
      return copy;
    });
    try {
      await firstValueFrom(
        this.http
          .delete<void>(`${this.baseUrl}/subscriptions/${encodeURIComponent(key)}`)
          .pipe(timeout(15000)),
      );
      return true;
    } catch {
      this.subscriptions.set(previousMap);
      this.snackBar?.open('No se pudo quitar la suscripción de esta sede.', 'Cerrar', {
        duration: 3500,
      });
      return false;
    }
  }

  async createAvailabilityWatch(
    payload: CreateAvailabilityWatchPayload,
  ): Promise<AvailabilityWatch> {
    if (!this.requireLoginOrRedirect('Inicia sesión para crear alertas de cancha libre.')) {
      throw new Error('AUTH_REQUIRED');
    }
    if (!this.http) throw new Error('HTTP_UNAVAILABLE');
    const created = await firstValueFrom(
      this.http
        .post<AvailabilityWatch>(`${this.baseUrl}/availability`, {
          ...payload,
          canal: 'in_app',
        })
        .pipe(timeout(15000)),
    );
    this.availabilityWatches.update((list) => [created, ...list]);
    if (created.sedeId != null) {
      void this.loadSummary();
    }
    return created;
  }

  async toggleAvailabilityWatch(watchId: string, activa: boolean): Promise<boolean> {
    if (!this.isLoggedIn() || !this.http) return false;
    const previous = this.availabilityWatches();
    this.availabilityWatches.update((list) =>
      list.map((w) => (w.id === watchId ? { ...w, activa } : w)),
    );
    try {
      const updated = await firstValueFrom(
        this.http
          .patch<AvailabilityWatch>(`${this.baseUrl}/availability/${encodeURIComponent(watchId)}`, {
            activa,
          })
          .pipe(timeout(15000)),
      );
      this.availabilityWatches.update((list) => list.map((w) => (w.id === watchId ? updated : w)));
      return true;
    } catch {
      this.availabilityWatches.set(previous);
      this.snackBar?.open('No se pudo actualizar la alerta de disponibilidad.', 'Cerrar', {
        duration: 3500,
      });
      return false;
    }
  }

  async deleteAvailabilityWatch(watchId: string): Promise<boolean> {
    if (!this.isLoggedIn() || !this.http) return false;
    const previous = this.availabilityWatches();
    this.availabilityWatches.update((list) => list.filter((w) => w.id !== watchId));
    try {
      await firstValueFrom(
        this.http
          .delete<void>(`${this.baseUrl}/availability/${encodeURIComponent(watchId)}`)
          .pipe(timeout(15000)),
      );
      return true;
    } catch {
      this.availabilityWatches.set(previous);
      this.snackBar?.open('No se pudo eliminar la alerta.', 'Cerrar', { duration: 3500 });
      return false;
    }
  }

  async markNotificationRead(notificationId: string): Promise<void> {
    if (!this.isLoggedIn() || !this.http) return;
    const target = this.notifications().find((n) => n.id === notificationId);
    if (!target || target.leida) return;

    const previous = this.notifications();
    const prevUnread = this.unreadCount();
    this.notifications.update((list) =>
      list.map((n) => (n.id === notificationId ? { ...n, leida: true } : n)),
    );
    this.unreadCount.set(Math.max(0, prevUnread - 1));

    try {
      await firstValueFrom(
        this.http
          .patch<void>(
            `${this.baseUrl}/notifications/${encodeURIComponent(notificationId)}/read`,
            {},
          )
          .pipe(timeout(15000)),
      );
    } catch {
      this.notifications.set(previous);
      this.unreadCount.set(prevUnread);
    }
  }

  async markAllRead(): Promise<void> {
    if (!this.isLoggedIn() || !this.http || this.unreadCount() === 0) return;
    const previous = this.notifications();
    const prevUnread = this.unreadCount();
    this.notifications.update((list) => list.map((n) => ({ ...n, leida: true })));
    this.unreadCount.set(0);

    try {
      await firstValueFrom(
        this.http.post<void>(`${this.baseUrl}/notifications/read-all`, {}).pipe(timeout(15000)),
      );
    } catch {
      this.notifications.set(previous);
      this.unreadCount.set(prevUnread);
    }
  }

  private applySummary(summary: AlertsSummaryResponse): void {
    const map = new Map<string, VenueSubscription>();
    for (const sub of summary.subscriptions ?? []) {
      map.set(String(sub.sedeId), sub);
    }
    this.subscriptions.set(map);
    this.availabilityWatches.set(summary.availabilityWatches ?? []);
    this.notifications.set(summary.notifications ?? []);
    this.unreadCount.set(summary.unreadCount ?? 0);
    this.todayCount.set(summary.todayCount ?? 0);
    this.dailyLimit.set(summary.dailyLimit ?? 8);
    this.channels.set(summary.channels ?? DEFAULT_CHANNELS);
  }

  private resetState(): void {
    this.subscriptions.set(new Map());
    this.availabilityWatches.set([]);
    this.notifications.set([]);
    this.unreadCount.set(0);
    this.todayCount.set(0);
    this.busyVenues.set(new Set());
    this.loading.set(false);
    this.loaded.set(false);
    this.error.set('');
  }

  private markVenueBusy(venueKey: string, busy: boolean): void {
    this.busyVenues.update((set) => {
      const copy = new Set(set);
      if (busy) copy.add(venueKey);
      else copy.delete(venueKey);
      return copy;
    });
  }
}
