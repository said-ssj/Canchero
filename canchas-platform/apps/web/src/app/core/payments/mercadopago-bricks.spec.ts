import { TestBed } from '@angular/core/testing';
import { describe, it, expect, afterEach } from 'vitest';
import { MercadoPagoBricks } from './mercadopago-bricks';
describe('Mercado Pago SDK lifecycle', () => {
  const win = window as Window & { MercadoPago?: unknown };
  afterEach(() => {
    delete win.MercadoPago;
    document.getElementById('mercadopago-sdk')?.remove();
  });
  it('shares one fixed SDK script between simultaneous loads', async () => {
    const loader = TestBed.inject(MercadoPagoBricks);
    const first = loader.load(),
      second = loader.load();
    expect(first).toBe(second);
    const script = document.getElementById('mercadopago-sdk') as HTMLScriptElement;
    expect(script.src).toBe('https://sdk.mercadopago.com/js/v2');
    expect(document.querySelectorAll('#mercadopago-sdk')).toHaveLength(1);
    class SDK {}
    win.MercadoPago = SDK;
    script.dispatchEvent(new Event('load'));
    expect(await first).toBe(SDK);
    expect(await second).toBe(SDK);
  });
  it('removes a failed script so the next explicit attempt can retry', async () => {
    const loader = TestBed.inject(MercadoPagoBricks);
    const first = loader.load();
    const rejected = expect(first).rejects.toThrow('No se pudo cargar');
    document.getElementById('mercadopago-sdk')!.dispatchEvent(new Event('error'));
    await rejected;
    expect(document.getElementById('mercadopago-sdk')).toBeNull();
    const next = loader.load();
    class SDK {}
    win.MercadoPago = SDK;
    document.getElementById('mercadopago-sdk')!.dispatchEvent(new Event('load'));
    expect(await next).toBe(SDK);
  });
});
