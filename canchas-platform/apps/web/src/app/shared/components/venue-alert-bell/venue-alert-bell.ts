import { Component, computed, inject, input } from '@angular/core';
import { MatBadgeModule } from '@angular/material/badge';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { VenueAlertsService } from '@core/services/venue-alerts.service';
import type { VenueAlertDialogData } from '../venue-alert-dialog/venue-alert-dialog';

@Component({
  selector: 'app-venue-alert-bell',
  imports: [MatButtonModule, MatIconModule, MatTooltipModule, MatBadgeModule, MatDialogModule],
  template: `
    <button
      mat-icon-button
      type="button"
      class="alert-btn venue-alert-bell"
      [class.is-overlay]="variant() === 'overlay'"
      [class.is-toolbar]="variant() === 'toolbar'"
      [class.is-active]="isActive()"
      [disabled]="isBusy()"
      [matBadge]="activeTypesCount()"
      [matBadgeHidden]="!isActive() || activeTypesCount() === 0"
      matBadgeSize="small"
      matBadgeColor="accent"
      [attr.aria-pressed]="isActive()"
      [attr.aria-label]="ariaLabel()"
      [matTooltip]="tooltipText()"
      (click)="onToggle($event)"
    >
      <mat-icon aria-hidden="true">{{
        isActive() ? 'notifications_active' : 'notifications_none'
      }}</mat-icon>
    </button>
  `,
  styles: `
    :host {
      display: inline-flex;
      overflow: visible;
    }
    .venue-alert-bell {
      transition:
        transform 0.16s ease,
        color 0.16s ease;
    }
    .venue-alert-bell.is-overlay {
      width: 28px;
      height: 28px;
      padding: 0;
      border-radius: 4px;
      background: #173126e8;
      color: #ffffff;
    }
    .venue-alert-bell.is-overlay.is-active {
      background: #ffd166;
      color: #172719;
    }
    .venue-alert-bell.is-overlay mat-icon {
      width: 22px;
      height: 22px;
      font-size: 22px;
    }
    .venue-alert-bell.is-overlay .mat-mdc-button-touch-target {
      width: 28px;
      height: 28px;
    }
    .venue-alert-bell.is-toolbar {
      color: var(--color-ink-700, #334155);
    }
    .venue-alert-bell.is-toolbar.is-active {
      color: var(--color-brand-orange, #ea580c);
    }
  `,
})
export class VenueAlertBell {
  private readonly alerts = inject(VenueAlertsService);
  private readonly dialog = inject(MatDialog, { optional: true });
  private readonly snackBar = inject(MatSnackBar, { optional: true });

  readonly venueId = input.required<string>();
  readonly venueName = input.required<string>();
  readonly distrito = input<string>('');
  readonly ciudad = input<string>('');
  readonly sports = input<string[]>([]);
  readonly variant = input<'overlay' | 'toolbar'>('overlay');

  protected readonly isActive = computed(() => this.alerts.isVenueSubscribed(this.venueId()));
  protected readonly activeTypesCount = computed(
    () => this.alerts.subscriptionFor(this.venueId())?.tipos.length ?? 0,
  );
  protected readonly isBusy = computed(() => this.alerts.isVenueBusy(this.venueId()));

  protected readonly tooltipText = computed(() =>
    this.isActive()
      ? `Campanita activa (${this.activeTypesCount()} alertas) · Clic para desactivar`
      : 'Activar campanita de alertas de esta sede',
  );

  protected readonly ariaLabel = computed(
    () =>
      (this.isActive() ? 'Desactivar campanita de alertas: ' : 'Activar campanita de alertas: ') +
      this.venueName(),
  );

  protected async onToggle(event: Event): Promise<void> {
    event.stopPropagation();
    event.preventDefault();
    const outcome = await this.alerts.toggleVenueBell({
      id: this.venueId(),
      nombre: this.venueName(),
      distrito: this.distrito(),
      ciudad: this.ciudad(),
    });
    if (outcome === 'activated') {
      const ref = this.snackBar?.open(
        `Campanita activada para ${this.venueName()}`,
        'Personalizar',
        { duration: 4000 },
      );
      ref?.onAction().subscribe(() => this.openConfig());
    } else if (outcome === 'deactivated') {
      this.snackBar?.open(`Campanita desactivada para ${this.venueName()}`, 'Cerrar', {
        duration: 2800,
      });
    }
  }

  async openConfig(mode: 'venue' | 'availability' = 'venue'): Promise<void> {
    if (
      !this.alerts.requireLoginOrRedirect(
        'Inicia sesión para personalizar las alertas de esta sede.',
      )
    ) {
      return;
    }
    const data: VenueAlertDialogData = {
      mode,
      venueId: this.venueId(),
      venueName: this.venueName(),
      distrito: this.distrito(),
      ciudad: this.ciudad(),
      sports: this.sports(),
    };
    const { VenueAlertDialog } = await import('../venue-alert-dialog/venue-alert-dialog');
    this.dialog?.open(VenueAlertDialog, {
      data,
      width: '560px',
      maxWidth: '94vw',
      autoFocus: false,
    });
  }
}
