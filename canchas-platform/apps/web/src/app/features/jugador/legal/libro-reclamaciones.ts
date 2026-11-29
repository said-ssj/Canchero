import { HttpClient } from '@angular/common/http';
import { Component, effect, inject, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatDividerModule } from '@angular/material/divider';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatRadioModule } from '@angular/material/radio';
import { MatSelectModule } from '@angular/material/select';
import { MatSnackBar } from '@angular/material/snack-bar';
import { AuthService } from '@core/auth/auth.service';
import { environment } from '@env/environment';
import { firstValueFrom, timeout } from 'rxjs';

export interface ClaimReceipt {
  id: string;
  codigoHoja: string;
  fechaRegistro: string;
  fechaLimiteRespuesta: string;
  consumidorNombres: string;
  tipoDocumento: string;
  numeroDocumento: string;
  domicilio: string;
  telefono: string;
  correo: string;
  esMenor: boolean;
  padreTutor?: string | null;
  bienContratado: 'SERVICIO' | 'PRODUCTO';
  montoReclamado?: number | null;
  codigoReserva?: string | null;
  descripcionBien: string;
  tipoHoja: 'RECLAMO' | 'QUEJA';
  detalle: string;
  pedido: string;
  estado: string;
}

@Component({
  selector: 'app-libro-reclamaciones',
  imports: [
    FormsModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatCheckboxModule,
    MatDividerModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatRadioModule,
    MatSelectModule,
  ],
  templateUrl: './libro-reclamaciones.html',
  styleUrl: './legal.css',
})
export class LibroReclamacionesPage {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService, { optional: true });
  private readonly snackBar = inject(MatSnackBar, { optional: true });

  private readonly claimsUrl = `${environment.apiUrl}/claims`;

  protected consumidorNombres = '';
  protected tipoDocumento: 'DNI' | 'CE' | 'PASAPORTE' | 'RUC' = 'DNI';
  protected numeroDocumento = '';
  protected domicilio = '';
  protected telefono = '';
  protected correo = '';
  protected esMenor = false;
  protected padreTutor = '';
  protected bienContratado: 'SERVICIO' | 'PRODUCTO' = 'SERVICIO';
  protected montoReclamado = '';
  protected codigoReserva = '';
  protected descripcionBien = '';
  protected tipoHoja: 'RECLAMO' | 'QUEJA' = 'RECLAMO';
  protected detalle = '';
  protected pedido = '';

  protected readonly submitting = signal(false);
  protected readonly errorMessage = signal('');
  protected readonly submittedReceipt = signal<ClaimReceipt | null>(null);
  protected readonly myClaims = signal<ClaimReceipt[]>([]);
  protected readonly isLoggedIn = signal(false);

  constructor() {
    effect(() => {
      const u = this.auth?.user?.();
      untracked(() => {
        this.isLoggedIn.set(!!u?.id);
        if (u?.id) {
          if (!this.consumidorNombres && u.nombre) this.consumidorNombres = u.nombre;
          if (!this.correo && (u.correo || u.email)) this.correo = u.correo || u.email || '';
          if (!this.telefono && u.telefono) this.telefono = u.telefono;
          void this.loadMyClaims();
        } else {
          this.myClaims.set([]);
        }
      });
    });
  }

  protected async submit(): Promise<void> {
    this.errorMessage.set('');
    if (this.submitting()) return;

    if (!this.consumidorNombres.trim() || this.consumidorNombres.trim().length < 3) {
      this.errorMessage.set('Ingresa tus nombres y apellidos completos.');
      return;
    }
    if (!this.numeroDocumento.trim()) {
      this.errorMessage.set('Ingresa el número de documento.');
      return;
    }
    if (!this.domicilio.trim() || this.domicilio.trim().length < 5) {
      this.errorMessage.set('Ingresa tu domicilio completo.');
      return;
    }
    if (!this.correo.trim() || !this.correo.includes('@')) {
      this.errorMessage.set('Ingresa un correo electrónico válido.');
      return;
    }
    if (this.esMenor && (!this.padreTutor.trim() || this.padreTutor.trim().length < 3)) {
      this.errorMessage.set('Para menores de edad indica el nombre del padre, madre o tutor.');
      return;
    }
    if (this.descripcionBien.trim().length < 5) {
      this.errorMessage.set('Describe brevemente el servicio o producto contratado.');
      return;
    }
    if (this.detalle.trim().length < 15) {
      this.errorMessage.set('Explica el detalle de tu reclamo o queja (mínimo 15 caracteres).');
      return;
    }
    if (this.pedido.trim().length < 10) {
      this.errorMessage.set('Indica tu pedido concreto (mínimo 10 caracteres).');
      return;
    }

    const parsedAmount = this.montoReclamado.trim() ? Number(this.montoReclamado.trim()) : null;
    if (parsedAmount !== null && (!Number.isFinite(parsedAmount) || parsedAmount < 0)) {
      this.errorMessage.set('Ingresa un monto válido mayor o igual a 0.');
      return;
    }

    this.submitting.set(true);
    try {
      const receipt = await firstValueFrom(
        this.http
          .post<ClaimReceipt>(this.claimsUrl, {
            consumidorNombres: this.consumidorNombres.trim(),
            tipoDocumento: this.tipoDocumento,
            numeroDocumento: this.numeroDocumento.trim(),
            domicilio: this.domicilio.trim(),
            telefono: this.telefono.trim(),
            correo: this.correo.trim(),
            esMenor: this.esMenor,
            padreTutor: this.esMenor ? this.padreTutor.trim() : null,
            bienContratado: this.bienContratado,
            montoReclamado: parsedAmount,
            codigoReserva: this.codigoReserva.trim() || null,
            descripcionBien: this.descripcionBien.trim(),
            tipoHoja: this.tipoHoja,
            detalle: this.detalle.trim(),
            pedido: this.pedido.trim(),
          })
          .pipe(timeout(15000)),
      );
      this.submittedReceipt.set(receipt);
      if (this.isLoggedIn()) {
        this.myClaims.update((list) => [receipt, ...list]);
      }
      this.snackBar?.open(`Hoja de reclamación registrada: ${receipt.codigoHoja}`, 'Cerrar', {
        duration: 4000,
      });
    } catch (err: unknown) {
      const msg =
        typeof err === 'object' &&
        err !== null &&
        'error' in err &&
        typeof (err as { error?: { message?: string } }).error?.message === 'string'
          ? (err as { error: { message: string } }).error.message
          : 'No pudimos registrar tu hoja de reclamación. Revisa los datos e intenta otra vez.';
      this.errorMessage.set(msg);
    } finally {
      this.submitting.set(false);
    }
  }

  protected resetForm(): void {
    this.submittedReceipt.set(null);
    this.errorMessage.set('');
    this.descripcionBien = '';
    this.detalle = '';
    this.pedido = '';
    this.montoReclamado = '';
    this.codigoReserva = '';
  }

  protected printReceipt(): void {
    if (typeof window !== 'undefined' && typeof window.print === 'function') {
      window.print();
    }
  }

  protected async loadMyClaims(): Promise<void> {
    if (!this.isLoggedIn()) return;
    try {
      const items = await firstValueFrom(
        this.http.get<ClaimReceipt[]>(`${this.claimsUrl}/my`).pipe(timeout(15000)),
      );
      this.myClaims.set(items ?? []);
    } catch {
      // No bloquear la página si falla el historial
    }
  }

  protected formatLimaDate(iso: string | null | undefined): string {
    if (!iso) return '';
    const date = new Date(iso);
    if (Number.isNaN(date.getTime())) return iso;
    return date.toLocaleString('es-PE', {
      timeZone: 'America/Lima',
      day: '2-digit',
      month: '2-digit',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  }
}
