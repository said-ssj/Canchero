import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '@core/auth/auth.service';
import { Login } from './login';

describe('Login (botón de Google)', () => {
  function setup() {
    const auth = {
      loginError: signal(''),
      login: vi.fn(() => of(null)),
      isOwner: vi.fn(() => false),
    };
    TestBed.configureTestingModule({
      imports: [Login],
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: auth },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap({}) } },
        },
      ],
    });
    const fixture = TestBed.createComponent(Login);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance as any };
  }

  it('ofrece un botón de registro de jugador separado del inicio de sesión', () => {
    const { fixture } = setup();
    const link = fixture.nativeElement.querySelector('a.btn-create-player') as HTMLAnchorElement;
    expect(link).toBeTruthy();
    expect(link.textContent).toContain('Crear cuenta de jugador');
    expect(link.getAttribute('href')).toBe('/registro?rol=jugador');
  });

  it('usa la clase aislada btn-google-signin sin estilos secundarios ni directivas Material', () => {
    const { fixture } = setup();
    const button = fixture.nativeElement.querySelector(
      '.google-login button',
    ) as HTMLButtonElement | null;

    expect(button).not.toBeNull();
    expect(button?.type).toBe('button');
    expect(button?.classList.contains('btn-google-signin')).toBe(true);
    expect(button?.classList.contains('btn-login-secondary')).toBe(false);
    expect(button?.hasAttribute('mat-button')).toBe(false);
    expect(button?.hasAttribute('mat-stroked-button')).toBe(false);
    expect(button?.hasAttribute('mat-raised-button')).toBe(false);
    expect(button?.hasAttribute('mat-flat-button')).toBe(false);
  });

  it('renderiza el ícono SVG original de Google de 18x18 sin fondo blanco y la etiqueta esperada', () => {
    const { fixture } = setup();
    const button = fixture.nativeElement.querySelector(
      'button.btn-google-signin',
    ) as HTMLButtonElement | null;
    const icon = button?.querySelector('img.google-signin-icon') as HTMLImageElement | null;
    const label = button?.querySelector('.google-signin-label');

    expect(icon).not.toBeNull();
    expect(icon?.getAttribute('src')).toBe('images/google-icon-logo.svg');
    expect(icon?.getAttribute('width')).toBe('18');
    expect(icon?.getAttribute('height')).toBe('18');
    expect(icon?.getAttribute('aria-hidden')).toBe('true');
    expect(label?.textContent?.trim()).toBe('Continuar con Google');
  });

  it('muestra estado de carga accesible cuando googlePending está activo', () => {
    const { fixture, component } = setup();
    component.googlePending.set(true);
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector(
      'button.btn-google-signin',
    ) as HTMLButtonElement | null;

    expect(button?.disabled).toBe(true);
    expect(button?.getAttribute('aria-busy')).toBe('true');
    expect(button?.querySelector('.google-signin-label')?.textContent?.trim()).toBe(
      'Conectando con Google…',
    );
  });

  it('no renderiza el botón de Continuar como invitado en la pantalla de login', () => {
    const { fixture } = setup();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.btn-login-guest')).toBeNull();
    expect(el.textContent).not.toContain('Continuar como invitado');
  });
});
