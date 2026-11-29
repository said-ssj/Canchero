import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom, timeout } from 'rxjs';
import { environment } from '../../../environments/environment';

export interface PaymentState {
  id: string;
  reservaId: number;
  estado: string;
  monto: number;
  cancha: string;
  sede: string;
  fecha: string;
  horario: string;
  cupos: number;
  ingresosUtilizados: number;
  passToken: string | null;
  expiresAt: string;
  courtId: string;
  hours: number[];
  paymentStatus: string | null;
  canResume: boolean;
  direccion: string | null;
  codigoReserva: string | null;
  estadoPase: 'activo' | 'agotado' | 'vencido' | 'revocado' | 'no_disponible';
  publicPassUrl: string | null;
  testMode: boolean;
  checkoutRaiz?: string;
  totalOperacion?: number;
  bloques?: {
    id: string;
    reservaId: number;
    fecha: string;
    horario: string;
    hours: number[];
    monto: number;
  }[];
}
export interface CardConfiguration {
  available: boolean;
  testMode: boolean;
  publicKey: string;
  integration: string;
}
export interface CardSession {
  reservation: PaymentState;
  attemptId: string | null;
  paymentId: string | null;
  status: string;
}
export interface CardFormData {
  token: string;
  payment_method_id: string;
  issuer_id?: string;
  installments: number;
  payer: { email: string; identification?: { type: string; number: string } };
}
export interface CardPaymentResult {
  paymentId: string | null;
  status: string;
  reservation: PaymentState;
}
@Injectable({ providedIn: 'root' })
export class MercadoPagoApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiUrl}/payments/mercadopago`;
  open(url: string) {
    openMercadoPago(url);
  }
  byBooking(id: string) {
    return firstValueFrom(
      this.http
        .get<PaymentState>(`${this.base}/bookings/${encodeURIComponent(id)}`)
        .pipe(timeout(15000)),
    );
  }
  capabilities() {
    return firstValueFrom(
      this.http
        .get<{ available: boolean; testMode: boolean }>(`${this.base}/capabilities`)
        .pipe(timeout(15000)),
    );
  }
  start(request: {
    courtId: string;
    fecha?: string;
    hours?: number[];
    cupos: number;
    idempotencyKey: string;
    selections?: { fecha: string; hours: number[] }[];
  }) {
    return firstValueFrom(
      this.http
        .post<{ id: string; checkoutUrl: string; expiresAt: string; testMode: boolean }>(
          `${this.base}/checkout`,
          request,
        )
        .pipe(timeout(30000)),
    );
  }
  cardConfig() {
    return firstValueFrom(
      this.http
        .get<CardConfiguration>(`${this.base}/cards/config`, {
          headers: { 'Cache-Control': 'no-store' },
        })
        .pipe(timeout(15000)),
    );
  }
  prepareCard(request: Parameters<MercadoPagoApi['start']>[0]) {
    return firstValueFrom(
      this.http.post<CardSession>(`${this.base}/cards/checkouts`, request).pipe(timeout(30000)),
    );
  }
  cardSession(id: string) {
    return firstValueFrom(
      this.http
        .get<CardSession>(`${this.base}/cards/checkouts/${encodeURIComponent(id)}`, {
          headers: { 'Cache-Control': 'no-store' },
        })
        .pipe(timeout(30000)),
    );
  }
  payCard(id: string, attemptId: string, data: CardFormData) {
    // Copia solo los campos tokenizados necesarios: no reenviar monto, PAN, CVV ni datos extra.
    return firstValueFrom(
      this.http
        .post<CardPaymentResult>(`${this.base}/cards/checkouts/${encodeURIComponent(id)}/pay`, {
          attemptId,
          token: data.token,
          paymentMethodId: data.payment_method_id,
          issuerId: data.issuer_id || null,
          installments: data.installments,
          payer: {
            email: data.payer.email,
            identification: data.payer.identification
              ? { type: data.payer.identification.type, number: data.payer.identification.number }
              : null,
          },
        })
        .pipe(timeout(30000)),
    );
  }
  state(id: string) {
    return firstValueFrom(
      this.http
        .get<PaymentState>(`${this.base}/checkouts/${encodeURIComponent(id)}`)
        .pipe(timeout(15000)),
    );
  }
  refresh(id: string, paymentId: string) {
    return firstValueFrom(
      this.http
        .post<PaymentState>(`${this.base}/checkouts/${encodeURIComponent(id)}/refresh`, {
          paymentId,
        })
        .pipe(timeout(20000)),
    );
  }
}

export function openMercadoPago(url: string): void {
  const target = new URL(url);
  if (
    target.protocol !== 'https:' ||
    !['www.mercadopago.com.pe', 'www.mercadopago.com', 'mercadopago.com.pe'].includes(
      target.hostname,
    ) ||
    target.username ||
    target.password
  )
    throw new Error('El proveedor no devolvió un enlace de pago válido.');
  window.location.assign(target.href);
}
