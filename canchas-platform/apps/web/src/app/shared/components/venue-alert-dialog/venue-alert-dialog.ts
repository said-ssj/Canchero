import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTabsModule } from '@angular/material/tabs';
import {
  ALERT_TYPE_META,
  ALL_ALERT_TYPES,
  type AlertTypeCode,
  VenueAlertsService,
} from '@core/services/venue-alerts.service';

export interface VenueAlertDialogData {
  mode?: 'venue' | 'availability';
  venueId?: string;
  venueName?: string;
  distrito?: string;
  ciudad?: string;
  sports?: string[];
  initialFecha?: string;
  initialHora?: string;
  availableDistricts?: string[];
  availableSports?: string[];
}

@Component({
  selector: 'app-venue-alert-dialog',
  imports: [
    FormsModule,
    MatDialogModule,
    MatTabsModule,
    MatSlideToggleModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatDatepickerModule,
    MatButtonModule,
    MatIconModule,
  ],
  providers: [provideNativeDateAdapter()],
  template: `
    <h2 mat-dialog-title class="alert-dialog-title">
      <mat-icon aria-hidden="true">notifications_active</mat-icon>
      <span>{{
        data.venueName ? 'Alertas · ' + data.venueName : 'Avísame cuando haya cancha libre'
      }}</span>
    </h2>

    <mat-dialog-content class="alert-dialog-content">
      <div class="channel-status-banner" role="note">
        <mat-icon aria-hidden="true">notifications</mat-icon>
        <div>
          <strong>Canal activo: En la app</strong>
          <span>Correo electrónico y WhatsApp figuran como Próximamente.</span>
        </div>
      </div>

      <mat-tab-group [selectedIndex]="initialTabIndex()" dynamicHeight>
        @if (hasVenue()) {
          <mat-tab label="Alertas de esta sede">
            <div class="tab-panel-body">
              <div class="master-toggle-card">
                <div>
                  <strong>Campanita activa para esta sede</strong>
                  <p>Activa o desactiva cada tipo de aviso según lo que necesites.</p>
                </div>
                <mat-slide-toggle
                  [checked]="masterActive()"
                  (change)="onMasterToggle($event.checked)"
                  color="primary"
                  aria-label="Activar campanita para esta sede"
                />
              </div>

              <div class="types-list">
                @for (code of allTypes; track code) {
                  <div class="type-row">
                    <div class="type-row-info">
                      <mat-icon class="type-icon" aria-hidden="true">{{
                        typeMeta[code].icon
                      }}</mat-icon>
                      <div>
                        <span class="type-label">{{ typeMeta[code].label }}</span>
                        <span class="type-desc">{{ typeMeta[code].description }}</span>
                      </div>
                    </div>
                    <mat-slide-toggle
                      [checked]="isTypeEnabled(code)"
                      (change)="toggleType(code, $event.checked)"
                      color="primary"
                      [attr.aria-label]="typeMeta[code].label"
                    />
                  </div>
                }
              </div>

              <div class="tab-actions">
                <button
                  mat-flat-button
                  color="primary"
                  type="button"
                  [disabled]="savingSubscription()"
                  (click)="saveSubscription()"
                >
                  {{ savingSubscription() ? 'Guardando…' : 'Guardar alertas de esta sede' }}
                </button>
              </div>
            </div>
          </mat-tab>
        }

        <mat-tab label="Avísame si se libera">
          <form class="tab-panel-body availability-form" (ngSubmit)="createWatch()">
            @if (hasVenue()) {
              <p class="availability-scope-chip">
                <mat-icon aria-hidden="true">stadium</mat-icon>
                <span
                  >Sede: <strong>{{ data.venueName }}</strong> ({{ data.distrito }})</span
                >
              </p>
            } @else {
              <mat-form-field appearance="outline" subscriptSizing="dynamic">
                <mat-label>Distrito</mat-label>
                <mat-select [(ngModel)]="watchDistrito" name="distrito" required>
                  @for (dist of districtOptions(); track dist) {
                    <mat-option [value]="dist">{{ dist }}</mat-option>
                  }
                </mat-select>
              </mat-form-field>
            }

            <mat-form-field appearance="outline" subscriptSizing="dynamic">
              <mat-label>Deporte (opcional)</mat-label>
              <mat-select [(ngModel)]="watchDeporte" name="deporte">
                <mat-option value="">Cualquier deporte</mat-option>
                @for (sp of sportOptions(); track sp) {
                  <mat-option [value]="sp">{{ sp }}</mat-option>
                }
              </mat-select>
            </mat-form-field>

            <div class="availability-grid">
              <mat-form-field appearance="outline" subscriptSizing="dynamic">
                <mat-label>Fecha</mat-label>
                <input
                  matInput
                  [matDatepicker]="watchDatePicker"
                  [min]="minDate"
                  [ngModel]="watchDateObj()"
                  (ngModelChange)="watchDateObj.set($event)"
                  name="fecha"
                  readonly
                  required
                />
                <mat-datepicker-toggle matIconSuffix [for]="watchDatePicker" />
                <mat-datepicker #watchDatePicker />
              </mat-form-field>

              <mat-form-field appearance="outline" subscriptSizing="dynamic">
                <mat-label>Desde</mat-label>
                <mat-select [(ngModel)]="watchStartHour" name="horaInicio" required>
                  @for (h of startHourOptions; track h) {
                    <mat-option [value]="h">{{ h }}</mat-option>
                  }
                </mat-select>
              </mat-form-field>

              <mat-form-field appearance="outline" subscriptSizing="dynamic">
                <mat-label>Hasta</mat-label>
                <mat-select [(ngModel)]="watchEndHour" name="horaFin" required>
                  @for (h of endHourOptions; track h) {
                    <mat-option [value]="h">{{ h }}</mat-option>
                  }
                </mat-select>
              </mat-form-field>
            </div>

            @if (watchError()) {
              <p class="form-error" role="alert">{{ watchError() }}</p>
            }

            <div class="tab-actions">
              <button mat-flat-button color="primary" type="submit" [disabled]="savingWatch()">
                <mat-icon aria-hidden="true">notifications_active</mat-icon>
                {{ savingWatch() ? 'Activando alerta…' : 'Activar alerta de cancha libre' }}
              </button>
            </div>
          </form>
        </mat-tab>
      </mat-tab-group>
    </mat-dialog-content>

    <mat-dialog-actions align="end">
      <button mat-button type="button" mat-dialog-close>Cerrar</button>
    </mat-dialog-actions>
  `,
  styles: `
    .alert-dialog-title {
      display: flex;
      align-items: center;
      gap: 10px;
      font-weight: 700;
    }
    .alert-dialog-title mat-icon {
      color: var(--color-brand-orange, #ea580c);
    }
    .alert-dialog-content {
      min-width: min(520px, 82vw);
      max-width: 560px;
      padding-top: 8px;
    }
    .channel-status-banner {
      display: flex;
      align-items: center;
      gap: 10px;
      padding: 10px 12px;
      border-radius: 10px;
      border: 1px solid var(--color-border, #e2e8f0);
      background: var(--color-surface-muted, #f8fafc);
      margin-bottom: 12px;
      font-size: 12.5px;
    }
    .channel-status-banner mat-icon {
      color: var(--color-brand-green, #15803d);
      flex-shrink: 0;
    }
    .channel-status-banner div {
      display: flex;
      flex-direction: column;
      gap: 2px;
    }
    .channel-status-banner span {
      color: var(--color-ink-600, #475569);
    }
    .tab-panel-body {
      padding: 14px 2px 6px;
      display: flex;
      flex-direction: column;
      gap: 12px;
    }
    .master-toggle-card {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 12px;
      padding: 12px;
      border-radius: 10px;
      border: 1px solid var(--color-border, #e2e8f0);
      background: var(--color-surface-muted, #f8fafc);
    }
    .master-toggle-card p {
      margin: 2px 0 0;
      font-size: 12px;
      color: var(--color-ink-600, #475569);
    }
    .types-list {
      display: flex;
      flex-direction: column;
      gap: 10px;
    }
    .type-row {
      display: flex;
      justify-content: space-between;
      align-items: center;
      gap: 12px;
      padding: 8px 4px;
      border-bottom: 1px solid var(--color-border, #e2e8f0);
    }
    .type-row:last-child {
      border-bottom: 0;
    }
    .type-row-info {
      display: flex;
      align-items: flex-start;
      gap: 10px;
    }
    .type-icon {
      font-size: 20px;
      width: 20px;
      height: 20px;
      color: var(--color-brand-green, #15803d);
      margin-top: 2px;
    }
    .type-label {
      display: block;
      font-size: 13.5px;
      font-weight: 600;
    }
    .type-desc {
      display: block;
      font-size: 12px;
      color: var(--color-ink-600, #475569);
    }
    .availability-scope-chip {
      display: inline-flex;
      align-items: center;
      gap: 8px;
      margin: 0;
      padding: 8px 12px;
      border-radius: 8px;
      border: 1px solid var(--color-border, #e2e8f0);
      font-size: 13px;
    }
    .availability-grid {
      display: grid;
      grid-template-columns: repeat(3, minmax(0, 1fr));
      gap: 10px;
    }
    .tab-actions {
      display: flex;
      justify-content: flex-end;
      padding-top: 6px;
    }
    .form-error {
      margin: 0;
      color: #dc2626;
      font-size: 12.5px;
      font-weight: 500;
    }
    @media (max-width: 600px) {
      .availability-grid {
        grid-template-columns: 1fr;
      }
    }
  `,
})
export class VenueAlertDialog {
  protected readonly data = inject<VenueAlertDialogData>(MAT_DIALOG_DATA);
  private readonly dialogRef = inject(MatDialogRef<VenueAlertDialog>);
  private readonly alerts = inject(VenueAlertsService);
  private readonly snackBar = inject(MatSnackBar, { optional: true });

  protected readonly allTypes = ALL_ALERT_TYPES;
  protected readonly typeMeta = ALERT_TYPE_META;

  protected readonly hasVenue = computed(() => Boolean(this.data.venueId));
  protected readonly initialTabIndex = computed(() =>
    this.hasVenue() && this.data.mode === 'availability' ? 1 : 0,
  );

  protected readonly masterActive = signal(true);
  protected readonly selectedTypes = signal<Set<AlertTypeCode>>(new Set(ALL_ALERT_TYPES));
  protected readonly savingSubscription = signal(false);

  protected readonly minDate = new Date(new Date().setHours(0, 0, 0, 0));
  protected readonly watchDateObj = signal<Date>(this.resolveInitialDate(this.data.initialFecha));
  protected watchDistrito = this.data.distrito || this.data.availableDistricts?.[0] || '';
  protected watchDeporte = '';
  protected watchStartHour = this.resolveInitialStartHour(this.data.initialHora);
  protected watchEndHour = this.resolveInitialEndHour(this.watchStartHour);
  protected readonly savingWatch = signal(false);
  protected readonly watchError = signal('');

  protected readonly startHourOptions = Array.from(
    { length: 15 },
    (_, i) => `${String(i + 8).padStart(2, '0')}:00`,
  );
  protected readonly endHourOptions = Array.from(
    { length: 15 },
    (_, i) => `${String(i + 9).padStart(2, '0')}:00`,
  );

  protected readonly districtOptions = computed(() => {
    const list = this.data.availableDistricts ?? [];
    if (this.watchDistrito && !list.includes(this.watchDistrito)) {
      return [this.watchDistrito, ...list];
    }
    return list;
  });

  protected readonly sportOptions = computed(() => {
    const merged = [...(this.data.sports ?? []), ...(this.data.availableSports ?? [])];
    return [...new Set(merged.map((s) => s.trim()).filter(Boolean))];
  });

  constructor() {
    if (this.data.venueId) {
      const existing = this.alerts.subscriptionFor(this.data.venueId);
      if (existing) {
        this.masterActive.set(existing.activa);
        this.selectedTypes.set(new Set(existing.tipos));
      }
    }
  }

  protected isTypeEnabled(code: AlertTypeCode): boolean {
    return this.masterActive() && this.selectedTypes().has(code);
  }

  protected onMasterToggle(checked: boolean): void {
    this.masterActive.set(checked);
    if (checked && this.selectedTypes().size === 0) {
      this.selectedTypes.set(new Set(ALL_ALERT_TYPES));
    }
  }

  protected toggleType(code: AlertTypeCode, checked: boolean): void {
    this.selectedTypes.update((set) => {
      const copy = new Set(set);
      if (checked) copy.add(code);
      else copy.delete(code);
      return copy;
    });
    if (checked && !this.masterActive()) {
      this.masterActive.set(true);
    } else if (this.selectedTypes().size === 0) {
      this.masterActive.set(false);
    }
  }

  protected async saveSubscription(): Promise<void> {
    if (!this.data.venueId || this.savingSubscription()) return;
    this.savingSubscription.set(true);
    try {
      const saved = await this.alerts.saveVenueSubscription(
        this.data.venueId,
        ALL_ALERT_TYPES.filter((t) => this.selectedTypes().has(t)),
        this.masterActive(),
      );
      if (saved) {
        this.snackBar?.open(
          saved.activa
            ? `Alertas guardadas para ${this.data.venueName || 'la sede'}`
            : `Campanita desactivada para ${this.data.venueName || 'la sede'}`,
          'Cerrar',
          { duration: 3000 },
        );
        this.dialogRef.close(saved);
      }
    } finally {
      this.savingSubscription.set(false);
    }
  }

  protected async createWatch(): Promise<void> {
    this.watchError.set('');
    if (!this.hasVenue() && !this.watchDistrito.trim()) {
      this.watchError.set('Elige el distrito donde buscas cancha.');
      return;
    }
    if (this.watchEndHour <= this.watchStartHour) {
      this.watchError.set('La hora hasta debe ser mayor que la hora desde.');
      return;
    }
    const d = this.watchDateObj();
    const fechaIso = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(
      d.getDate(),
    ).padStart(2, '0')}`;

    this.savingWatch.set(true);
    try {
      const created = await this.alerts.createAvailabilityWatch({
        sedeId: this.data.venueId ? Number(this.data.venueId) : null,
        distrito: this.hasVenue() ? this.data.distrito : this.watchDistrito.trim(),
        deporte: this.watchDeporte.trim() || null,
        fecha: fechaIso,
        horaInicio: this.watchStartHour,
        horaFin: this.watchEndHour,
      });
      this.snackBar?.open(
        `Alerta activa: te avisaremos en la app si se libera cancha el ${fechaIso}.`,
        'Cerrar',
        { duration: 4000 },
      );
      this.dialogRef.close(created);
    } catch (err: unknown) {
      const msg =
        typeof err === 'object' &&
        err !== null &&
        'error' in err &&
        typeof (err as { error?: { message?: string } }).error?.message === 'string'
          ? (err as { error: { message: string } }).error.message
          : 'No pudimos activar tu alerta de disponibilidad.';
      this.watchError.set(msg);
    } finally {
      this.savingWatch.set(false);
    }
  }

  private resolveInitialDate(iso?: string): Date {
    if (iso && /^\d{4}-\d{2}-\d{2}$/.test(iso)) {
      const [y, m, d] = iso.split('-').map(Number);
      const parsed = new Date(y, m - 1, d);
      if (parsed >= this.minDate) return parsed;
    }
    return new Date(this.minDate);
  }

  private resolveInitialStartHour(hora?: string): string {
    if (hora && /^\d{2}:00$/.test(hora)) {
      const h = Number(hora.slice(0, 2));
      if (h >= 8 && h <= 22) return hora;
    }
    return '19:00';
  }

  private resolveInitialEndHour(start: string): string {
    const h = Math.min(23, Number(start.slice(0, 2)) + 2);
    return `${String(h).padStart(2, '0')}:00`;
  }
}
