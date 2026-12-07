import { DOCUMENT, CurrencyPipe } from '@angular/common';
import { Component, DestroyRef, computed, effect, inject, signal, untracked } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { PaymentTrustBar } from '@shared/components/payment-trust-bar/payment-trust-bar';
import { ThemeService } from '@core/theme/theme.service';
import {
  MercadoPagoApi,
  CardConfiguration,
  CardSession,
  CardFormData,
} from '@core/payments/mercadopago-api';
import { MercadoPagoBricks, BrickController } from '@core/payments/mercadopago-bricks';

@Component({
  imports: [
    CurrencyPipe,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatProgressBarModule,
    PaymentTrustBar,
  ],
  templateUrl: './card-payment.html',
  styleUrl: './card-payment.css',
})
export class CardPayment {
  private readonly api = inject(MercadoPagoApi);
  private readonly sdk = inject(MercadoPagoBricks);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly theme = inject(ThemeService);
  private readonly document = inject(DOCUMENT);
  readonly session = signal<CardSession | null>(null);
  readonly config = signal<CardConfiguration | null>(null);
  readonly loading = signal(true);
  readonly processing = signal(false);
  readonly ready = signal(false);
  readonly error = signal('');
  readonly message = signal('');
  readonly canFill = computed(() => {
    const s = this.session();
    return !!s && s.reservation.canResume && ['new', 'rechazado'].includes(s.status);
  });
  private controller?: BrickController;
  private mountedKey = '';
  private dead = false;
  private serial = 0;
  private mounts = Promise.resolve();
  private timer?: ReturnType<typeof setTimeout>;
  private polls = 0;
  private pendingAttempt?: string;
  private viewReady = false;
  readonly mountId = 'canchero-card-payment';

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.dead = true;
      this.serial++;
      clearTimeout(this.timer);
      void this.controller?.unmount();
    });
    effect(() => {
      this.theme.isDark();
      this.canFill();
      const s = this.session();
      this.config();
      if (this.viewReady && s && !this.processing()) untracked(() => this.scheduleMount());
    });
  }
  ngAfterViewInit() {
    this.viewReady = true;
    void this.reload();
  }
  async reload() {
    if (this.processing() || this.dead) return;
    const id = this.route.snapshot.queryParamMap.get('checkout');
    if (!id || !/^[0-9a-f-]{36}$/i.test(id)) {
      this.loading.set(false);
      this.error.set('No se encontró una reserva válida para pagar.');
      return;
    }
    clearTimeout(this.timer);
    this.loading.set(true);
    this.error.set('');
    try {
      const config = await this.api.cardConfig();
      if (!config.available || !config.publicKey)
        throw new Error('El formulario de tarjeta todavía requiere configuración del servidor.');
      const session = await this.api.cardSession(id);
      if (this.dead) return;
      this.config.set(config);
      this.session.set(session);
      await this.applyStatus();
    } catch (e: unknown) {
      if (!this.dead) this.error.set(this.errorMessage(e));
    } finally {
      if (!this.dead) this.loading.set(false);
    }
  }
  private scheduleMount() {
    const version = ++this.serial;
    this.mounts = this.mounts
      .then(async () => {
        if (this.dead || version !== this.serial) return;
        const session = this.session(),
          config = this.config();
        const key =
          session && config
            ? [
                this.theme.isDark(),
                config.publicKey,
                this.canFill()
                  ? `card:${session.reservation.id}:${session.reservation.totalOperacion ?? session.reservation.monto}`
                  : `status:${session.paymentId}`,
              ].join('|')
            : '';
        // Mantener el desafio 3DS montado durante las consultas periodicas de estado.
        if (this.controller && key === this.mountedKey) return;
        this.ready.set(false);
        await this.controller?.unmount();
        this.controller = undefined;
        this.mountedKey = '';
        if (!session || !config || (!this.canFill() && !session.paymentId)) return;
        try {
          const MercadoPago = await this.sdk.load();
          if (this.dead || version !== this.serial) return;
          const builder = new MercadoPago(config.publicKey, { locale: 'es-PE' }).bricks();
          const dark = this.theme.isDark();
          const tokens = this.document.defaultView?.getComputedStyle(this.document.documentElement);
          const color = (name: string, fallback: string) =>
            tokens?.getPropertyValue(name).trim() || fallback;
          const style = {
            theme: dark ? 'dark' : 'default',
            customVariables: {
              baseColor: color('--primary', '#27802D'),
              textPrimaryColor: color('--ink', dark ? '#f1f5f9' : '#17212b'),
              textSecondaryColor: color('--muted', dark ? '#cbd5e1' : '#526171'),
              inputBackgroundColor: color('--surface', dark ? '#212121' : '#ffffff'),
              outlinePrimaryColor: dark
                ? color('--color-slate-400', '#8a8a8a')
                : color('--line', '#94a3b8'),
              outlineSecondaryColor: dark ? '#666666' : color('--line', '#94a3b8'),
              errorColor: color('--danger', '#b91c1c'),
              buttonTextColor: '#ffffff',
              fontSizeMedium: '16px',
              inputVerticalPadding: '12px',
              inputHorizontalPadding: '12px',
              inputBorderWidth: '1px',
              inputFocusedBorderWidth: '2px',
              formInputsTextTransform: 'none',
              borderRadiusSmall: '4px',
              borderRadiusMedium: '4px',
              borderRadiusLarge: '4px',
              borderRadiusFull: '4px',
              formPadding: '0px',
              formBackgroundColor: color('--surface', dark ? '#212121' : '#ffffff'),
            },
          };
          const callbacks = {
            onReady: () => {
              if (!this.dead) this.ready.set(true);
            },
            onError: () => {
              if (!this.dead)
                this.error.set('Revisa los datos o vuelve a cargar el formulario seguro.');
            },
            onSubmit: async (formData: CardFormData) => {
              if (!(await this.submit(formData)))
                throw new Error(this.error() || 'No se completó el envío del pago.');
            },
          };
          const controller = this.canFill()
            ? await builder.create('cardPayment', this.mountId, {
                initialization: {
                  amount: session.reservation.totalOperacion ?? session.reservation.monto,
                },
                customization: {
                  visual: { style, hideFormTitle: true },
                  paymentMethods: { minInstallments: 1, maxInstallments: 1 },
                },
                callbacks,
              })
            : await builder.create('statusScreen', this.mountId, {
                initialization: { paymentId: session.paymentId },
                customization: { visual: { style } },
                callbacks: { onReady: callbacks.onReady, onError: callbacks.onError },
              });
          if (this.dead || version !== this.serial) await controller.unmount();
          else {
            this.controller = controller;
            this.mountedKey = key;
          }
        } catch (e: unknown) {
          if (!this.dead) this.error.set(this.errorMessage(e));
        }
      })
      .catch(() => {
        if (!this.dead) this.error.set('No se pudo actualizar el formulario. Vuelve a cargarlo.');
      });
  }
  async submit(formData: CardFormData): Promise<boolean> {
    const session = this.session();
    if (!session || !this.canFill() || this.processing() || this.dead) return false;
    this.processing.set(true);
    this.error.set('');
    if (!this.pendingAttempt) {
      this.pendingAttempt = crypto.randomUUID();
      this.polls = 0;
    }
    try {
      const result = await this.api.payCard(session.reservation.id, this.pendingAttempt, formData);
      if (this.dead) return false;
      this.session.set({
        reservation: result.reservation,
        attemptId: this.pendingAttempt,
        paymentId: result.paymentId,
        status: result.status === 'uncertain' ? 'incierto' : result.status,
      });
      if (result.status === 'rechazado') this.pendingAttempt = undefined;
      await this.applyStatus();
      return true;
    } catch (e: unknown) {
      if (this.dead) return false;
      if ((e as { error?: { paymentStatus?: string } })?.error?.paymentStatus === 'not_created') {
        this.session.set({
          ...session,
          status: 'rechazado',
          attemptId: this.pendingAttempt ?? null,
        });
        this.pendingAttempt = undefined;
        clearTimeout(this.timer);
        this.message.set('No se creó un pago. Revisa los datos y vuelve a intentarlo.');
        this.error.set(this.errorMessage(e));
        return false;
      }
      // Un timeout del navegador no demuestra rechazo. Consultar sin volver a enviar tarjeta.
      this.session.set({ ...session, status: 'incierto', attemptId: this.pendingAttempt ?? null });
      this.error.set(this.errorMessage(e));
      this.poll();
      return false;
    } finally {
      if (!this.dead) this.processing.set(false);
    }
  }
  private async applyStatus() {
    const s = this.session();
    if (!s) return;
    if (['new', 'rechazado'].includes(s.status)) {
      this.pendingAttempt = undefined;
      clearTimeout(this.timer);
    }
    if (s.reservation.estado !== 'pendiente') {
      await this.router.navigate(['/pago/resultado'], {
        queryParams: { checkout: s.reservation.id, payment_id: s.paymentId || undefined },
        replaceUrl: true,
      });
      return;
    }
    this.message.set(
      s.status === 'rechazado'
        ? 'El pago fue rechazado. Revisa los datos o prueba otra tarjeta.'
        : s.status === 'incierto'
          ? 'Estamos comprobando si el pago se recibió. No vuelvas a pagar hasta conocer el resultado.'
          : s.status === 'pendiente' || s.status === 'aprobado'
            ? 'Completa la verificación bancaria si aparece. La reserva se confirma después de verificar el pago.'
            : '',
    );
    if (['incierto', 'pendiente', 'aprobado'].includes(s.status)) this.poll();
  }
  private poll() {
    clearTimeout(this.timer);
    if (!this.dead && this.polls++ < 120) this.timer = setTimeout(() => void this.reload(), 5000);
  }
  private errorMessage(e: unknown): string {
    const server = e as { error?: { message?: string } };
    if (server?.error?.message) return server.error.message;
    if (e instanceof Error && e.message && e.name !== 'TimeoutError') return e.message;
    return 'No se pudo consultar el pago. Actualiza su estado antes de volver a intentarlo.';
  }
}
