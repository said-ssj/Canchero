import { CommonModule } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { OwnerVerificationService } from '@core/services/owner-verification.service';
import { ToastService } from '@core/services/toast.service';
import { firstValueFrom } from 'rxjs';

export interface ReportProblemDialogData {
  bookingId: number;
  venueName: string;
  courtName: string;
  fecha: string;
  horario: string;
}

@Component({
  selector: 'app-report-problem-dialog',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
  ],
  template: `
    <h2 mat-dialog-title>Reportar problema con la reserva</h2>
    <mat-dialog-content>
      <p style="margin-top: 0">
        <strong>{{ data.venueName }}</strong> · {{ data.courtName }} ({{ data.fecha }} ·
        {{ data.horario }})
      </p>
      <p style="font-size: 0.85rem; color: var(--muted, #64748b)">
        Tu reporte bloquea la liquidación interna del saldo mientras revisamos el caso. Si
        corresponde una devolución, se mostrará como pendiente hasta confirmar su realización.
      </p>

      <div style="display: grid; gap: 12px; margin-top: 8px">
        <mat-form-field appearance="outline" style="width: 100%">
          <mat-label>¿Qué ocurrió?</mat-label>
          <mat-select [(ngModel)]="reasonCode">
            <mat-option value="CANCHA_NO_EXISTE">La cancha no existe o no coincide</mat-option>
            <mat-option value="NO_DEJARON_ENTRAR">No me dejaron entrar al local</mat-option>
            <mat-option value="NO_COINCIDE_RESERVA">Horario o condiciones incumplidas</mat-option>
            <mat-option value="OTRO">Otro problema grave</mat-option>
          </mat-select>
        </mat-form-field>

        <mat-form-field appearance="outline" style="width: 100%">
          <mat-label>Cuéntanos qué sucedió (mín. 10 caracteres)</mat-label>
          <textarea matInput rows="3" [(ngModel)]="description"></textarea>
        </mat-form-field>

        @if (error(); as err) {
          <p role="alert" style="margin: 0; color: var(--danger, #dc2626); font-size: 0.85rem">
            {{ err }}
          </p>
        }
      </div>
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button type="button" [disabled]="submitting()" (click)="close()">Cerrar</button>
      <button
        mat-flat-button
        color="warn"
        type="button"
        [disabled]="submitting()"
        (click)="submit()"
      >
        {{ submitting() ? 'Enviando…' : 'Enviar reporte' }}
      </button>
    </mat-dialog-actions>
  `,
})
export class ReportProblemDialogComponent {
  readonly data = inject<ReportProblemDialogData>(MAT_DIALOG_DATA);
  private readonly dialogRef = inject(MatDialogRef<ReportProblemDialogComponent>);
  private readonly verification = inject(OwnerVerificationService);
  private readonly toast = inject(ToastService);

  reasonCode: 'CANCHA_NO_EXISTE' | 'NO_DEJARON_ENTRAR' | 'NO_COINCIDE_RESERVA' | 'OTRO' =
    'CANCHA_NO_EXISTE';
  description = '';
  readonly submitting = signal(false);
  readonly error = signal<string | null>(null);

  close(): void {
    this.dialogRef.close(false);
  }

  async submit(): Promise<void> {
    const clean = this.description.trim();
    if (clean.length < 10) {
      this.error.set('Describe el problema con al menos 10 caracteres.');
      return;
    }
    this.submitting.set(true);
    this.error.set(null);
    try {
      await firstValueFrom(
        this.verification.reportBookingProblem(this.data.bookingId, this.reasonCode, clean),
      );
      this.toast.show('Reporte enviado. El pago quedó congelado en revisión para tu protección.');
      this.dialogRef.close(true);
    } catch (err: any) {
      this.error.set(err?.error?.message || 'No se pudo enviar el reporte.');
    } finally {
      this.submitting.set(false);
    }
  }
}
