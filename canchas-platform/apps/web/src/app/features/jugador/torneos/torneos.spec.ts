import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { AuthService } from '@core/auth/auth.service';
import { environment } from '@env/environment';
import { beforeEach, describe, expect, it } from 'vitest';
import { TorneosPage } from './torneos';

describe('TorneosPage - Fase 11: Próximamente con registro de interés', () => {
  let fixture: ComponentFixture<TorneosPage>;
  let component: TorneosPage;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TorneosPage],
      providers: [
        provideNoopAnimations(),
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: { currentUser: () => ({ id: 'u-1', email: 'capitan@example.com' }) },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(TorneosPage);
    component = fixture.componentInstance;
    httpMock = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  });

  it('valida correo en cliente y envía correo + deporte al endpoint /api/tournaments/interest', async () => {
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Próximamente');

    component['correo'].set('invalido');
    await component['submit']();
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('correo electrónico válido');

    component['correo'].set('capitan@example.com');
    component['deporte'].set('Pádel');
    const pending = component['submit']();
    const req = httpMock.expectOne(`${environment.apiUrl}/tournaments/interest`);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ correo: 'capitan@example.com', deporte: 'Pádel' });

    req.flush({
      registered: true,
      alreadyRegistered: false,
      deporte: 'Pádel',
      message: '¡Listo! Te avisaremos apenas abramos torneos de Pádel.',
    });
    await pending;
    fixture.detectChanges();

    expect(el.querySelector('[role="status"]')?.textContent).toContain('torneos de Pádel');
    httpMock.verify();
  });
});
