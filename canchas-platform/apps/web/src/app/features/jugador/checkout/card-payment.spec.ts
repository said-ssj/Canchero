import { TestBed, ComponentFixture } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest';
import { CardPayment } from './card-payment';
import { MercadoPagoApi } from '@core/payments/mercadopago-api';
import { MercadoPagoBricks } from '@core/payments/mercadopago-bricks';
import { ThemeService } from '@core/theme/theme.service';

describe('CardPayment secure checkout', () => {
  let fixture: ComponentFixture<CardPayment>;
  let api: any, create: any, unmount: any, dark: ReturnType<typeof signal<boolean>>, navigate: any;
  const id = '12345678-1234-1234-1234-123456789abc';
  const state = () => ({
    id,
    estado: 'pendiente',
    monto: 90,
    totalOperacion: 180,
    cupos: 2,
    canResume: true,
    sede: 'Sede real',
    cancha: 'Cancha 1',
    bloques: [],
  });
  async function settle() {
    fixture.detectChanges();
    await fixture.whenStable();
    await Promise.resolve();
    fixture.detectChanges();
    await fixture.whenStable();
    await fixture.componentInstance['mounts'];
  }
  beforeEach(async () => {
    dark = signal(false);
    unmount = vi.fn(async () => {});
    create = vi.fn(async () => ({ unmount }));
    api = {
      cardConfig: vi.fn(async () => ({
        available: true,
        publicKey: 'unit-test-public',
        testMode: true,
      })),
      cardSession: vi.fn(async () => ({
        reservation: state(),
        attemptId: null,
        paymentId: null,
        status: 'new',
      })),
      payCard: vi.fn(),
    };
    class SDK {
      bricks() {
        return { create };
      }
    }
    await TestBed.configureTestingModule({
      imports: [CardPayment],
      providers: [
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap({ checkout: id }) } },
        },
        { provide: MercadoPagoApi, useValue: api },
        { provide: MercadoPagoBricks, useValue: { load: vi.fn(async () => SDK) } },
        { provide: ThemeService, useValue: { isDark: dark } },
      ],
    }).compileComponents();
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(CardPayment);
  });
  afterEach(() => fixture.destroy());
  it('uses server amount and provider owned fields without prefilling email', async () => {
    await settle();
    expect(fixture.componentInstance.error()).toBe('');
    await fixture.componentInstance['mounts'];
    expect(create).toHaveBeenCalledTimes(1);
    const settings = create.mock.calls[0][2];
    expect(create.mock.calls[0][0]).toBe('cardPayment');
    expect(settings.initialization).toEqual({ amount: 180 });
    expect(settings.customization.visual.style.customVariables).toMatchObject({
      fontSizeMedium: '16px',
      inputVerticalPadding: '12px',
      borderRadiusMedium: '4px',
    });
    expect(fixture.nativeElement.querySelector('input')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('Sede real');
  });
  it('does not label the live configuration as test mode', async () => {
    api.cardConfig.mockResolvedValue({ available: true, publicKey: 'public', testMode: false });
    await settle();
    expect(fixture.nativeElement.querySelector('.test-notice')).toBeNull();
  });
  it('unmounts when destroyed and when theme changes', async () => {
    await settle();
    dark.set(true);
    await settle();
    expect(unmount).toHaveBeenCalledTimes(1);
    const darkStyle = create.mock.calls[1][2].customization.visual.style;
    expect(darkStyle.theme).toBe('dark');
    expect(darkStyle.customVariables.outlinePrimaryColor).toBe('#8a8a8a');
    expect(darkStyle.customVariables.outlineSecondaryColor).toBe('#666666');
    fixture.destroy();
    expect(unmount).toHaveBeenCalledTimes(2);
  });
  it('does not rebuild the bank challenge when polling the same payment', async () => {
    api.cardSession.mockResolvedValue({
      reservation: state(),
      attemptId: 'attempt',
      paymentId: '10001',
      status: 'pendiente',
    });
    await settle();
    expect(create.mock.calls[0][0]).toBe('statusScreen');
    await fixture.componentInstance.reload();
    await settle();
    expect(create).toHaveBeenCalledTimes(1);
    expect(unmount).not.toHaveBeenCalled();
    expect(navigate).not.toHaveBeenCalled();
  });
  it('awaits submit and blocks double clicks, without treating pending as approved', async () => {
    await settle();
    let finish!: (v: any) => void;
    api.payCard.mockImplementation(
      () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    );
    const form: any = {
      token: 'token',
      payment_method_id: 'visa',
      installments: 1,
      payer: { email: 'buyer@example.com' },
    };
    const running = create.mock.calls[0][2].callbacks.onSubmit(form);
    expect(fixture.componentInstance.processing()).toBe(true);
    await fixture.componentInstance.submit(form);
    expect(api.payCard).toHaveBeenCalledTimes(1);
    finish({ reservation: state(), paymentId: '10001', status: 'pendiente' });
    await running;
    await settle();
    expect(navigate).not.toHaveBeenCalled();
    expect(fixture.componentInstance.canFill()).toBe(false);
  });
  it('never mounts without configuration', async () => {
    api.cardConfig.mockResolvedValue({ available: false, publicKey: '' });
    await settle();
    expect(create).not.toHaveBeenCalled();
    expect(fixture.componentInstance.error()).toContain('configuración');
  });
  it('navigates only when the server confirms the reservation', async () => {
    api.cardSession.mockResolvedValue({
      reservation: { ...state(), estado: 'aprobado', canResume: false },
      attemptId: 'attempt',
      paymentId: '10001',
      status: 'aprobado',
    });
    await settle();
    expect(navigate).toHaveBeenCalledWith(
      ['/pago/resultado'],
      expect.objectContaining({ queryParams: { checkout: id, payment_id: '10001' } }),
    );
  });
  it('uses a fresh attempt after a lost response is later confirmed rejected', async () => {
    await settle();
    const form: any = {
      token: 'first-token',
      payment_method_id: 'visa',
      installments: 1,
      payer: { email: 'buyer@example.com' },
    };
    api.payCard.mockRejectedValueOnce(new Error('Connection lost'));
    await fixture.componentInstance.submit(form);
    const firstAttempt = api.payCard.mock.calls[0][1];
    api.cardSession.mockResolvedValue({
      reservation: state(),
      attemptId: firstAttempt,
      paymentId: '10001',
      status: 'rechazado',
    });
    await fixture.componentInstance.reload();
    await settle();
    api.payCard.mockResolvedValue({
      reservation: state(),
      paymentId: '10002',
      status: 'pendiente',
    });
    await fixture.componentInstance.submit({ ...form, token: 'new-token' });
    expect(api.payCard.mock.calls[1][1]).not.toBe(firstAttempt);
  });
  it('allows a fresh attempt immediately after an explicit provider rejection', async () => {
    await settle();
    const form: any = {
      token: 'test-token',
      payment_method_id: 'visa',
      installments: 1,
      payer: { email: 'buyer@example.test' },
    };
    api.payCard.mockRejectedValueOnce({
      status: 400,
      error: { message: 'Datos de prueba rechazados', paymentStatus: 'not_created' },
    });
    await expect(create.mock.calls[0][2].callbacks.onSubmit(form)).rejects.toThrow(
      'Datos de prueba rechazados',
    );
    expect(fixture.componentInstance.canFill()).toBe(true);
    expect(fixture.componentInstance.processing()).toBe(false);
    expect(fixture.componentInstance['timer']).toBeUndefined();
    const previousAttempt = api.payCard.mock.calls[0][1];
    api.payCard.mockResolvedValue({
      reservation: state(),
      paymentId: '10002',
      status: 'pendiente',
    });
    await fixture.componentInstance.submit({ ...form, token: 'new-test-token' });
    expect(api.payCard.mock.calls[1][1]).not.toBe(previousAttempt);
    expect(navigate).not.toHaveBeenCalled();
  });
});
