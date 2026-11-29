import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatSelectModule } from '@angular/material/select';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MAT_RIPPLE_GLOBAL_OPTIONS, provideNativeDateAdapter } from '@angular/material/core';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatExpansionModule } from '@angular/material/expansion';
import { AuthService } from '@core/auth/auth.service';
import { DatabaseService } from '@core/supabase/database.service';
import {
  GlobalDashboardService,
  GlobalDashboardData,
} from '@core/services/global-dashboard.service';
import { getLimaDate } from '@core/utils/availability.utils';

@Component({
  imports: [
    FormsModule,
    RouterLink,
    CurrencyPipe,
    DatePipe,
    DecimalPipe,
    MatCardModule,
    MatButtonModule,
    MatFormFieldModule,
    MatSelectModule,
    MatDatepickerModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    MatExpansionModule,
  ],
  providers: [
    provideNativeDateAdapter(),
    { provide: MAT_RIPPLE_GLOBAL_OPTIONS, useValue: { disabled: true } },
  ],
  templateUrl: './global-dashboard.html',
  styleUrl: './global-dashboard.css',
})
export class GlobalDashboard {
  private readonly api = inject(GlobalDashboardService);
  private readonly auth = inject(AuthService);
  private readonly db = inject(DatabaseService);
  private readonly router = inject(Router);
  readonly data = signal<GlobalDashboardData | null>(null);
  readonly loading = signal(false);
  readonly error = signal('');
  preset = 30;
  from: Date | null = this.initialDate(-29);
  to: Date | null = this.initialDate(0);
  readonly columns = ['sede', 'reservas', 'pendientes', 'cobros'];
  private sequence = 0;
  private dead = false;
  readonly activity = computed(() => {
    const rows = this.data()?.actividad ?? [];
    // A lo sumo 31 columnas; la tabla desplegable conserva cada dia original.
    const step = Math.max(1, Math.ceil(rows.length / 31));
    const result: { desde: string; hasta: string; reservas: number; cobros: number }[] = [];
    for (let i = 0; i < rows.length; i += step) {
      const group = rows.slice(i, i + step);
      result.push({
        desde: group[0].fecha,
        hasta: group.at(-1)!.fecha,
        reservas: group.reduce((n, d) => n + d.reservas, 0),
        cobros: group.reduce((n, d) => n + d.cobros, 0),
      });
    }
    const max = Math.max(1, ...result.map((d) => d.reservas));
    return result.map((d) => ({ ...d, height: (d.reservas / max) * 100 }));
  });
  readonly statuses = computed(() => {
    const p = this.data()?.periodo;
    return p
      ? [
          { name: 'Confirmadas', value: p.confirmadas },
          { name: 'Pendientes', value: p.pendientes },
          { name: 'Completadas', value: p.completadas },
          { name: 'Canceladas o inactivas', value: p.canceladas },
          {
            name: 'Otros estados',
            value: Math.max(
              0,
              p.reservas - p.confirmadas - p.pendientes - p.completadas - p.canceladas,
            ),
          },
        ]
      : [];
  });
  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.dead = true;
      this.sequence++;
    });
  }
  async ngOnInit() {
    await this.auth.ready;
    if (!this.dead) await this.load();
  }
  private initialDate(offset: number): Date {
    const date = new Date(getLimaDate() + 'T12:00:00');
    date.setDate(date.getDate() + offset);
    return date;
  }
  private iso(date: Date | null): string | null {
    if (!date || !Number.isFinite(date.getTime())) return null;
    return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
  }
  async selectPreset(days: number) {
    this.preset = days;
    if (!days) return;
    this.to = this.initialDate(0);
    this.from = this.initialDate(1 - days);
    await this.load();
  }
  async load() {
    if (!this.auth.isSuperAdmin()) {
      this.data.set(null);
      this.error.set('Este resumen es exclusivo del superadministrador.');
      return;
    }
    const from = this.iso(this.from),
      to = this.iso(this.to);
    if (!from || !to || from > to || (Date.parse(to) - Date.parse(from)) / 86400000 > 365) {
      this.error.set('Elige una fecha inicial y final válidas, con un máximo de 366 días.');
      return;
    }
    const seq = ++this.sequence,
      identity = this.auth.currentUser()?.id;
    this.loading.set(true);
    this.error.set('');
    this.data.set(null);
    try {
      const result = await this.api.load(from, to);
      if (
        this.dead ||
        seq !== this.sequence ||
        this.auth.currentUser()?.id !== identity ||
        !this.auth.isSuperAdmin()
      )
        return;
      this.data.set(result);
    } catch {
      if (!this.dead && seq === this.sequence)
        this.error.set('No pudimos consultar el resumen global. Reintenta en unos momentos.');
    } finally {
      if (!this.dead && seq === this.sequence) this.loading.set(false);
    }
  }
  async openVenues() {
    if (!this.auth.isSuperAdmin()) return;
    this.db.setManagementScope('all');
    await this.router.navigateByUrl('/admin/sedes');
  }
}
