import { CommonModule } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatCardModule } from '@angular/material/card';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatSelectModule } from '@angular/material/select';
import { MatStepperModule } from '@angular/material/stepper';
import {
  IdentityLookupResponse,
  OwnerVerificationApplication,
  OwnerVerificationService,
  SaveDraftPayload,
} from '@core/services/owner-verification.service';
import { SecureFileMetadata } from '@core/services/secure-file.service';
import { ToastService } from '@core/services/toast.service';
import { AuthService } from '@core/auth/auth.service';
import { SecureFileUploaderComponent } from '@shared/components/secure-file-uploader/secure-file-uploader';
import { firstValueFrom } from 'rxjs';

@Component({
  selector: 'app-owner-verification',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    MatButtonModule,
    MatButtonToggleModule,
    MatCardModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatProgressSpinnerModule,
    MatSelectModule,
    MatStepperModule,
    SecureFileUploaderComponent,
  ],
  templateUrl: './owner-verification.html',
  styleUrl: './owner-verification.css',
})
export class OwnerVerificationPage implements OnInit {
  readonly auth = inject(AuthService);
  private readonly verification = inject(OwnerVerificationService);
  private readonly toast = inject(ToastService);

  readonly loading = signal(true);
  readonly saving = signal(false);
  readonly submitting = signal(false);
  readonly lookupLoading = signal(false);
  readonly error = signal<string | null>(null);
  readonly application = signal<OwnerVerificationApplication | null>(null);
  readonly identityResult = signal<IdentityLookupResponse | null>(null);
  readonly devOtpPreview = signal<string | null>(null);

  // Capa 1
  tipoTitular: 'PERSONA_NATURAL' | 'EMPRESA' = 'PERSONA_NATURAL';
  dni = '';
  nombresCompletos = '';
  ruc = '';
  razonSocial = '';
  rucActividadEconomica = '';
  telefonoContacto = '';
  correoContacto = '';
  phoneOtpCode = '';
  emailOtpCode = '';

  // Capa 2
  tipoDocumentoLocal:
    'LICENCIA_MUNICIPAL' | 'TITULO_SUNARP' | 'CONTRATO_ALQUILER' | 'PODER_NOTARIAL' | '' = '';

  // Capa 3
  nombreSede = '';
  direccionDeclarada = '';
  distritoDeclarado = '';
  latitudDeclarada: number | null = null;
  longitudDeclarada: number | null = null;
  googleMapsUrl = '';
  videollamadaFechaLocal = '';

  // Capa 4
  metodoCobro: 'CUENTA_BANCARIA' | 'YAPE' = 'CUENTA_BANCARIA';
  bancoNombre = '';
  cuentaOCciRaw = '';
  yapeTelefono = '';
  titularCobroNombre = '';
  titularCobroDocumento = '';

  // Capa 5
  declaracionJuradaAceptada = false;

  readonly isReadOnly = computed(() => {
    const st = this.application()?.status;
    return st === 'EN_REVISION' || st === 'VERIFICADA' || st === 'SUSPENDIDA';
  });

  readonly statusBadgeText = computed(() => {
    switch (this.application()?.status) {
      case 'EN_REVISION':
        return 'En revisión';
      case 'VERIFICADA':
        return 'Cancha verificada';
      case 'SUSPENDIDA':
        return 'Suspendida';
      case 'RECHAZADA':
        return 'Observada (requiere corrección)';
      default:
        return 'Borrador';
    }
  });

  ngOnInit(): void {
    void this.loadDraft();
  }

  async loadDraft(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const app = await firstValueFrom(this.verification.getOrCreateDraft());
      this.hydrate(app);
    } catch (err: any) {
      this.error.set(err?.error?.message || 'No se pudo cargar tu solicitud de verificación.');
    } finally {
      this.loading.set(false);
    }
  }

  async saveDraft(
    stepIndex?: number,
    silent = false,
  ): Promise<OwnerVerificationApplication | null> {
    const current = this.application();
    if (!current || this.isReadOnly()) return current;

    this.saving.set(true);
    this.error.set(null);
    try {
      const payload: SaveDraftPayload = {
        currentStep: stepIndex ?? current.currentStep,
        tipoTitular: this.tipoTitular,
        dni: this.dni,
        nombresCompletos: this.nombresCompletos,
        ruc: this.ruc || null,
        razonSocial: this.razonSocial || null,
        rucActividadEconomica: this.rucActividadEconomica || null,
        telefonoContacto: this.telefonoContacto,
        correoContacto: this.correoContacto,
        tipoDocumentoLocal: this.tipoDocumentoLocal || null,
        nombreSede: this.nombreSede,
        direccionDeclarada: this.direccionDeclarada,
        distritoDeclarado: this.distritoDeclarado,
        latitudDeclarada: this.latitudDeclarada,
        longitudDeclarada: this.longitudDeclarada,
        googleMapsUrl: this.googleMapsUrl || null,
        videollamadaFecha: this.videollamadaFechaLocal
          ? new Date(this.videollamadaFechaLocal).toISOString()
          : null,
        metodoCobro: this.metodoCobro,
        bancoNombre: this.bancoNombre || null,
        cuentaOCciRaw: this.cuentaOCciRaw || null,
        yapeTelefono: this.yapeTelefono || null,
        titularCobroNombre: this.titularCobroNombre,
        titularCobroDocumento: this.titularCobroDocumento,
        declaracionJuradaAceptada: this.declaracionJuradaAceptada,
      };
      const updated = await firstValueFrom(this.verification.saveDraft(current.id, payload));
      this.hydrate(updated);
      this.cuentaOCciRaw = '';
      if (!silent) {
        this.toast.show('Borrador guardado correctamente');
      }
      return updated;
    } catch (err: any) {
      const msg = err?.error?.message || 'No se pudo guardar el borrador.';
      this.error.set(msg);
      this.toast.show(msg);
      return null;
    } finally {
      this.saving.set(false);
    }
  }

  async attachUploadedFile(
    field:
      | 'archivoDniFrente'
      | 'archivoDniReverso'
      | 'archivoSelfieDni'
      | 'archivoDocumentoLocal'
      | 'archivoFotoConCodigo'
      | 'archivoFotoCanchaGps',
    meta: SecureFileMetadata,
  ): Promise<void> {
    const current = this.application();
    if (!current || this.isReadOnly()) return;
    try {
      const updated = await firstValueFrom(
        this.verification.saveDraft(current.id, { [field]: meta.id }),
      );
      this.hydrate(updated);
      this.toast.show('Documento adjuntado y verificado como limpio');
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'No se pudo vincular el archivo.');
    }
  }

  async sendOtp(channel: 'PHONE' | 'EMAIL'): Promise<void> {
    const current = this.application();
    if (!current) return;
    await this.saveDraft(0, true);
    const dest = channel === 'PHONE' ? this.telefonoContacto : this.correoContacto;
    try {
      const res = await firstValueFrom(this.verification.sendOtp(current.id, channel, dest));
      this.devOtpPreview.set(res.devPreviewCode);
      this.toast.show(res.notice);
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'No se pudo enviar el código de verificación.');
    }
  }

  async verifyOtp(channel: 'PHONE' | 'EMAIL'): Promise<void> {
    const current = this.application();
    if (!current) return;
    const code = channel === 'PHONE' ? this.phoneOtpCode : this.emailOtpCode;
    try {
      const updated = await firstValueFrom(this.verification.verifyOtp(current.id, channel, code));
      this.hydrate(updated);
      this.toast.show(channel === 'PHONE' ? 'Celular verificado' : 'Correo verificado');
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'Código incorrecto o expirado.');
    }
  }

  async checkIdentity(): Promise<void> {
    const saved = await this.saveDraft(0, true);
    if (!saved) return;
    this.lookupLoading.set(true);
    try {
      const res = await firstValueFrom(this.verification.lookupIdentity(saved.id));
      this.identityResult.set(res);
      this.toast.show(res.message);
      await this.loadDraft();
    } catch (err: any) {
      this.toast.show(err?.error?.message || 'Error al validar identidad.');
    } finally {
      this.lookupLoading.set(false);
    }
  }

  useBrowserGps(): void {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      this.toast.show('Tu navegador no permite obtener GPS automáticamente.');
      return;
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        this.latitudDeclarada = Number(pos.coords.latitude.toFixed(7));
        this.longitudDeclarada = Number(pos.coords.longitude.toFixed(7));
        this.toast.show('Ubicación GPS capturada');
      },
      () => {
        this.toast.show(
          'No pudimos leer tu ubicación. Ingresa las coordenadas o el enlace de Maps.',
        );
      },
      { enableHighAccuracy: true, timeout: 8000 },
    );
  }

  async submitApplication(): Promise<void> {
    const saved = await this.saveDraft(4, true);
    if (!saved) return;
    this.submitting.set(true);
    this.error.set(null);
    try {
      const res = await firstValueFrom(this.verification.submitForReview(saved.id));
      this.hydrate(res);
      if (res.status === 'SUSPENDIDA') {
        this.toast.show('Solicitud suspendida por disputa de dirección');
      } else {
        this.toast.show('Solicitud enviada a revisión anti-fraude');
      }
    } catch (err: any) {
      const msg = err?.error?.message || 'Revisa los pasos requeridos antes de enviar.';
      this.error.set(msg);
      this.toast.show(msg);
    } finally {
      this.submitting.set(false);
    }
  }

  private hydrate(app: OwnerVerificationApplication): void {
    this.application.set(app);
    this.tipoTitular = app.tipoTitular || 'PERSONA_NATURAL';
    this.dni = app.dni || '';
    this.nombresCompletos = app.nombresCompletos || '';
    this.ruc = app.ruc || '';
    this.razonSocial = app.razonSocial || '';
    this.rucActividadEconomica = app.rucActividadEconomica || '';
    this.telefonoContacto = app.telefonoContacto || '';
    this.correoContacto = app.correoContacto || '';
    this.tipoDocumentoLocal = app.tipoDocumentoLocal || '';
    this.nombreSede = app.nombreSede || '';
    this.direccionDeclarada = app.direccionDeclarada || '';
    this.distritoDeclarado = app.distritoDeclarado || '';
    this.latitudDeclarada = app.latitudDeclarada;
    this.longitudDeclarada = app.longitudDeclarada;
    this.googleMapsUrl = app.googleMapsUrl || '';
    this.videollamadaFechaLocal = app.videollamadaFecha ? app.videollamadaFecha.slice(0, 16) : '';
    this.metodoCobro = app.metodoCobro || 'CUENTA_BANCARIA';
    this.bancoNombre = app.bancoNombre || '';
    this.yapeTelefono = app.yapeTelefono || '';
    this.titularCobroNombre = app.titularCobroNombre || '';
    this.titularCobroDocumento = app.titularCobroDocumento || '';
    this.declaracionJuradaAceptada = app.declaracionJuradaAceptada;
  }
}
