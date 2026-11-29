import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { describe, it, expect, afterEach } from 'vitest';
import { MercadoPagoApi } from './mercadopago-api';
describe('Card payment payload boundary', () => {
  afterEach(() => TestBed.inject(HttpTestingController).verify());
  it('only forwards tokenized fields and ignores amount and raw card extras', async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    const api = TestBed.inject(MercadoPagoApi);
    const http = TestBed.inject(HttpTestingController);
    const result = api.payCard('checkout', 'attempt', {
      token: 'ephemeral',
      payment_method_id: 'visa',
      installments: 1,
      payer: { email: 'buyer@example.com' },
      transaction_amount: 1,
      card_number: 'must-not-leave-browser',
      security_code: 'must-not-leave-browser',
    } as any);
    const req = http.expectOne((r) => r.url.endsWith('/cards/checkouts/checkout/pay'));
    expect(Object.keys(req.request.body).sort()).toEqual([
      'attemptId',
      'installments',
      'issuerId',
      'payer',
      'paymentMethodId',
      'token',
    ]);
    expect(JSON.stringify(req.request.body)).not.toContain('must-not-leave-browser');
    req.flush({ status: 'pendiente' });
    await result;
  });
});
