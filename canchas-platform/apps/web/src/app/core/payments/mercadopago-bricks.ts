import { DOCUMENT } from '@angular/common';
import { inject, Injectable } from '@angular/core';

export interface BrickController {
  unmount(): Promise<void>;
}
export interface BrickBuilder {
  create(
    type: 'cardPayment' | 'statusScreen',
    target: string,
    settings: Record<string, unknown>,
  ): Promise<BrickController>;
}
export interface MercadoPagoConstructor {
  new (publicKey: string, options: { locale: string }): { bricks(): BrickBuilder };
}
@Injectable({ providedIn: 'root' })
export class MercadoPagoBricks {
  private readonly document = inject(DOCUMENT);
  private loading?: Promise<MercadoPagoConstructor>;
  load(): Promise<MercadoPagoConstructor> {
    const win = this.document.defaultView as
      (Window & { MercadoPago?: MercadoPagoConstructor }) | null;
    if (!win) return Promise.reject(new Error('El formulario de pago necesita un navegador.'));
    if (win.MercadoPago) return Promise.resolve(win.MercadoPago);
    if (this.loading) return this.loading;
    this.loading = new Promise<MercadoPagoConstructor>((resolve, reject) => {
      const existing = this.document.getElementById('mercadopago-sdk') as HTMLScriptElement | null;
      const script = existing ?? this.document.createElement('script');
      const fail = () => {
        cleanup();
        script.remove();
        reject(new Error('No se pudo cargar el formulario seguro de Mercado Pago.'));
      };
      const ready = () => {
        if (!win.MercadoPago) {
          fail();
          return;
        }
        cleanup();
        resolve(win.MercadoPago);
      };
      const cleanup = () => {
        clearTimeout(timer);
        script.removeEventListener('load', ready);
        script.removeEventListener('error', fail);
      };
      const timer = setTimeout(fail, 20000);
      script.addEventListener('load', ready);
      script.addEventListener('error', fail);
      if (!existing) {
        script.id = 'mercadopago-sdk';
        script.src = 'https://sdk.mercadopago.com/js/v2';
        script.async = true;
        this.document.head.appendChild(script);
      } else if (script.src !== 'https://sdk.mercadopago.com/js/v2') fail();
    }).catch((error: unknown) => {
      this.loading = undefined;
      throw error;
    });
    return this.loading;
  }
}
