import { CommonModule } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelectModule } from '@angular/material/select';
import { MatTabsModule } from '@angular/material/tabs';
import {
  AdminDetailResponse,
  BookingProblemReport,
  HeldPayoutItem,
  OwnerVerificationApplication,
  OwnerVerificationService,
} from '@core/services/owner-verification.service';
import { ToastService } from '@core/services/toast.service';
import { firstValueFrom } from 'rxjs';

export interface SecureDocViewerState {
  label: string;
  url: string;
  isImage: boolean;
  mimeType: string;
  expiresAt: string;
}

@Component({
  selector: 'app-admin-verificaciones',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    MatButtonModule,
    MatCardModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
    MatSelectModule,
    MatTabsModule,
  ],
  templateUrl: './admin-verificaciones.html',
  styleUrl: './admin-verificaciones.css',
})
export class AdminVerificaciones implements OnInit {
  private readonly api = inject(OwnerVerificationService);
  private readonly toast = inject(ToastService);

  readonly loading = signal(true);
  readonly queue = signal<OwnerVerificationApplication[]>([]);
  readonly selectedDetail = signal<AdminDetailResponse | null>(null);
  readonly reports = signal<BookingProblemReport[]>([]);
  readonly payouts = signal<HeldPayoutItem[]>([]);
  readonly docPreview = signal<SecureDocViewerState | null>(null);
  readonly busy = signal(false);

  statusFilter = 'ALL';
  decisionReason = '';
  resolveDispute = false;
  reportNotes: Record<string, string> = {};

  // Campos editables de revisión
  checklistCapa1 = false;
  checklistCapa2 = false;
  checklistCapa3 = false;
  checklistCapa4 = false;
  checklistCapa5 = false;
  videollamadaFechaLocal = '';
  videollamadaEnlace = '';
  videollamadaEstado = 'PENDIENTE';
  visitaEstado = 'NO_PROGRAMADA';
  visitaNotas = '';
  manualSunatOk = false;

  ngOnInit(): void {
    void this.refreshAll();
  }

  async refreshAll(): Promise<void> {
    this.loading.set(true);
    try {
      const [queue, reports, payouts] = await Promise.all([
        firstValueFrom(this.api.listAdminQueue(this.statusFilter)),
        firstValueFrom(this.api.listAdminReports()),
        firstValueFrom(this.api.listAdminPayouts()),
      ]);
      this.queue.set(queue);
      this.reports.set(reports);
      this.payouts.set(payouts);
      if (this.selectedDetail()) {
        await this.selectApplication(this.selectedDetail()!.application.id);
      } else if (queue.length > 0) {
        await this.selectApplication(queue[0].id);
      }
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'No se pudo cargar la cola de verificaciones.');
    } finally {
      this.loading.set(false);
    }
  }

  async onFilterChange(): Promise<void> {
    const queue = await firstValueFrom(this.api.listAdminQueue(this.statusFilter));
    this.queue.set(queue);
  }

  async selectApplication(id: string): Promise<void> {
    this.docPreview.set(null);
    const detail = await firstValueFrom(this.api.getAdminDetail(id));
    this.selectedDetail.set(detail);
    const a = detail.application;
    this.checklistCapa1 = a.checklistCapa1Identidad;
    this.checklistCapa2 = a.checklistCapa2Local;
    this.checklistCapa3 = a.checklistCapa3Cancha;
    this.checklistCapa4 = a.checklistCapa4Cobro;
    this.checklistCapa5 = a.checklistCapa5Jurada;
    this.videollamadaFechaLocal = a.videollamadaFecha ? a.videollamadaFecha.slice(0, 16) : '';
    this.videollamadaEnlace = a.videollamadaEnlace || '';
    this.videollamadaEstado = a.videollamadaEstado || 'PENDIENTE';
    this.visitaEstado = a.visitaPresencialEstado || 'NO_PROGRAMADA';
    this.visitaNotas = a.visitaPresencialNotas || '';
    this.manualSunatOk = a.sunatValidado;
    this.resolveDispute = false;
  }

  async saveReviewChecklist(): Promise<void> {
    const detail = this.selectedDetail();
    if (!detail) return;
    this.busy.set(true);
    try {
      await firstValueFrom(
        this.api.updateAdminReview(detail.application.id, {
          checklistCapa1Identidad: this.checklistCapa1,
          checklistCapa2Local: this.checklistCapa2,
          checklistCapa3Cancha: this.checklistCapa3,
          checklistCapa4Cobro: this.checklistCapa4,
          checklistCapa5Jurada: this.checklistCapa5,
          videollamadaFecha: this.videollamadaFechaLocal
            ? new Date(this.videollamadaFechaLocal).toISOString()
            : null,
          videollamadaEnlace: this.videollamadaEnlace || null,
          videollamadaEstado: this.videollamadaEstado,
          visitaPresencialEstado: this.visitaEstado,
          visitaPresencialNotas: this.visitaNotas || null,
          rucEstadoActivoHabidoManual: this.manualSunatOk,
        }),
      );
      this.toast.show('Checklist e inspección actualizados');
      await this.selectApplication(detail.application.id);
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'Error al guardar revisión.');
    } finally {
      this.busy.set(false);
    }
  }

  async approve(): Promise<void> {
    const detail = this.selectedDetail();
    if (!detail) return;
    this.busy.set(true);
    try {
      await this.saveReviewChecklist();
      await firstValueFrom(
        this.api.approveApplication(
          detail.application.id,
          this.decisionReason || 'Verificación completa aprobada',
          this.resolveDispute,
        ),
      );
      this.toast.show('Sede aprobada y marcada como Verificada');
      this.decisionReason = '';
      await this.refreshAll();
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'No se pudo aprobar la solicitud.');
    } finally {
      this.busy.set(false);
    }
  }

  async reject(): Promise<void> {
    const detail = this.selectedDetail();
    if (!detail) return;
    this.busy.set(true);
    try {
      await firstValueFrom(this.api.rejectApplication(detail.application.id, this.decisionReason));
      this.toast.show('Solicitud rechazada con motivo registrado');
      this.decisionReason = '';
      await this.refreshAll();
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'Indica un motivo válido (mín. 10 caracteres).');
    } finally {
      this.busy.set(false);
    }
  }

  async suspend(): Promise<void> {
    const detail = this.selectedDetail();
    if (!detail) return;
    this.busy.set(true);
    try {
      await firstValueFrom(this.api.suspendApplication(detail.application.id, this.decisionReason));
      this.toast.show('Sede y solicitud suspendidas');
      this.decisionReason = '';
      await this.refreshAll();
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'Indica un motivo válido (mín. 10 caracteres).');
    } finally {
      this.busy.set(false);
    }
  }

  async openSecureDocument(fileId: string | null, label: string): Promise<void> {
    const detail = this.selectedDetail();
    if (!detail || !fileId) return;
    try {
      const signed = await firstValueFrom(
        this.api.getAdminDocumentViewerUrl(detail.application.id, fileId),
      );
      const resolvedUrl = this.api.resolveViewerUrl(signed.url);
      this.docPreview.set({
        label,
        url: resolvedUrl,
        isImage: signed.mimeType.startsWith('image/'),
        mimeType: signed.mimeType,
        expiresAt: signed.expiresAt,
      });
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'No se pudo generar la URL firmada.');
    }
  }

  async resolveReport(report: BookingProblemReport, approveRefund: boolean): Promise<void> {
    const note = (this.reportNotes[report.id] || '').trim();
    this.busy.set(true);
    try {
      await firstValueFrom(
        this.api.resolveAdminReport(
          report.id,
          approveRefund,
          note || (approveRefund ? 'Reembolso aprobado tras revisión' : 'Reclamo desestimado'),
        ),
      );
      this.toast.show(
        approveRefund
          ? 'Solicitud aprobada; devolución pendiente del proveedor'
          : 'Reporte rechazado',
      );
      await this.refreshAll();
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'No se pudo resolver el reporte.');
    } finally {
      this.busy.set(false);
    }
  }
}
