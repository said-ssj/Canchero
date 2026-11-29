import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { signal } from '@angular/core';
import { PwaInstallService } from '@core/services/pwa-install.service';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { PwaInstallBanner } from './pwa-install-banner';

describe('PwaInstallBanner - Fase 11: Banner de instalación PWA', () => {
  let fixture: ComponentFixture<PwaInstallBanner>;

  const canPromptInstall = signal(true);
  const isIosSafari = signal(false);
  const showBanner = signal(true);
  const installSpy = vi.fn(async () => 'accepted' as const);
  const dismissSpy = vi.fn(() => showBanner.set(false));

  beforeEach(async () => {
    vi.clearAllMocks();
    canPromptInstall.set(true);
    isIosSafari.set(false);
    showBanner.set(true);

    await TestBed.configureTestingModule({
      imports: [PwaInstallBanner],
      providers: [
        provideNoopAnimations(),
        {
          provide: PwaInstallService,
          useValue: {
            canPromptInstall,
            isIosSafari,
            showBanner,
            install: installSpy,
            dismiss: dismissSpy,
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(PwaInstallBanner);
    fixture.detectChanges();
  });

  it('renderiza el banner cuando está disponible y ejecuta install al hacer clic', async () => {
    const el = fixture.nativeElement as HTMLElement;
    const region = el.querySelector('[role="region"]');
    expect(region).toBeTruthy();
    expect(el.textContent).toContain('Instala Canchero en tu dispositivo');

    const btn = el.querySelector<HTMLButtonElement>('.pwa-install-btn')!;
    btn.click();
    await Promise.resolve();
    expect(installSpy).toHaveBeenCalledOnce();
  });

  it('oculta el banner al presionar el botón cerrar', () => {
    const el = fixture.nativeElement as HTMLElement;
    const closeBtn = el.querySelector<HTMLButtonElement>('.pwa-close-btn')!;
    closeBtn.click();
    fixture.detectChanges();

    expect(dismissSpy).toHaveBeenCalledOnce();
    expect(el.querySelector('[role="region"]')).toBeNull();
  });
});
