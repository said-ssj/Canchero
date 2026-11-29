import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MatBadgeModule } from '@angular/material/badge';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatDividerModule } from '@angular/material/divider';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTabsModule } from '@angular/material/tabs';
import { MatTooltipModule } from '@angular/material/tooltip';
import {
  ALERT_TYPE_META,
  ALL_ALERT_TYPES,
  type AlertTypeCode,
  type VenueSubscription,
  VenueAlertsService,
} from '@core/services/venue-alerts.service';
import { DatabaseService } from '@core/supabase/database.service';
import { VenueAlertDialog } from '@shared/components/venue-alert-dialog/venue-alert-dialog';

@Component({
  selector: 'app-notificaciones',
  imports: [
    RouterLink,
    MatBadgeModule,
    MatButtonModule,
    MatCardModule,
    MatChipsModule,
    MatDialogModule,
    MatDividerModule,
    MatIconModule,
    MatProgressBarModule,
    MatSlideToggleModule,
    MatTabsModule,
    MatTooltipModule,
  ],
  templateUrl: './notificaciones.html',
  styleUrl: './notificaciones.css',
})
export class NotificacionesPage {
  protected readonly alerts = inject(VenueAlertsService);
  private readonly db = inject(DatabaseService);
  private readonly dialog = inject(MatDialog);
  private readonly snackBar = inject(MatSnackBar, { optional: true });

  protected readonly allTypes = ALL_ALERT_TYPES;
  protected readonly typeMeta = ALERT_TYPE_META;

  protected readonly subscriptionsList = computed(() => [...this.alerts.subscriptions().values()]);
  protected readonly watchesList = this.alerts.availabilityWatches;
  protected readonly notificationsList = this.alerts.notifications;
  protected readonly unreadCount = this.alerts.unreadCount;
  protected readonly todayCount = this.alerts.todayCount;
  protected readonly dailyLimit = this.alerts.dailyLimit;
  protected readonly channels = this.alerts.channels;

  private readonly availableDistricts = computed(() =>
    [
      ...new Set(
        this.db
          .getVenuesPublicos()
          .map((v) => (v.distrito || '').trim())
          .filter(Boolean),
      ),
    ].sort((a, b) => a.localeCompare(b, 'es')),
  );

  private readonly availableSports = computed(() => {
    const sports = new Set<string>();
    for (const v of this.db.getVenuesPublicos()) {
      for (const c of v.canchas) {
        const label = (c.formato || c.tipo || '').trim();
        if (label) sports.add(label);
      }
    }
    return [...sports].sort((a, b) => a.localeCompare(b, 'es'));
  });

  protected openCreateAvailabilityWatch(): void {
    this.dialog.open(VenueAlertDialog, {
      data: {
        mode: 'availability',
        availableDistricts: this.availableDistricts(),
        availableSports: this.availableSports(),
      },
      width: '560px',
      maxWidth: '94vw',
      autoFocus: false,
    });
  }

  protected openVenueConfig(sub: VenueSubscription): void {
    this.dialog.open(VenueAlertDialog, {
      data: {
        mode: 'venue',
        venueId: String(sub.sedeId),
        venueName: sub.sedeNombre,
        distrito: sub.distrito,
        ciudad: sub.ciudad,
      },
      width: '560px',
      maxWidth: '94vw',
      autoFocus: false,
    });
  }

  protected async toggleSubscriptionMaster(
    sub: VenueSubscription,
    checked: boolean,
  ): Promise<void> {
    const tipos = checked && sub.tipos.length === 0 ? [...ALL_ALERT_TYPES] : sub.tipos;
    await this.alerts.saveVenueSubscription(sub.sedeId, tipos, checked);
  }

  protected async toggleSubscriptionType(
    sub: VenueSubscription,
    type: AlertTypeCode,
    checked: boolean,
  ): Promise<void> {
    const set = new Set(sub.tipos);
    if (checked) set.add(type);
    else set.delete(type);
    const nextTypes = ALL_ALERT_TYPES.filter((t) => set.has(t));
    await this.alerts.saveVenueSubscription(
      sub.sedeId,
      nextTypes,
      nextTypes.length > 0 && (sub.activa || checked),
    );
  }

  protected async removeSubscription(sub: VenueSubscription): Promise<void> {
    const ok = await this.alerts.removeVenueSubscription(sub.sedeId);
    if (ok) {
      this.snackBar?.open(`Se quitó la campanita de ${sub.sedeNombre}`, 'Cerrar', {
        duration: 2800,
      });
    }
  }

  protected formatLimaDateTime(iso: string | null | undefined): string {
    if (!iso) return '';
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) return iso;
    return date.toLocaleString('es-PE', {
      timeZone: 'America/Lima',
      day: '2-digit',
      month: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
    });
  }
}
