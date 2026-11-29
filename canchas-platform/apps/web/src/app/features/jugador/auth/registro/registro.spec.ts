import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '@core/auth/auth.service';
import { Registro } from './registro';

describe('Registro y verificación de dueños', () => {
  for (const role of ['jugador', 'dueno']) {
    it(`completa primero el perfil de ${role} sin abrir directamente el panel`, () => {
      const auth = {
        register: vi.fn(() => of({ id: 'test-user', rol: 'PLAYER' })),
        isOwner: () => false,
      };
      TestBed.configureTestingModule({
        imports: [Registro],
        providers: [
          provideRouter([]),
          { provide: AuthService, useValue: auth },
          {
            provide: ActivatedRoute,
            useValue: { snapshot: { queryParamMap: convertToParamMap({ rol: role }) } },
          },
        ],
      });
      const fixture = TestBed.createComponent(Registro);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const component = fixture.componentInstance as any;
      component.nombre.set('Cuenta de prueba');
      component.email.set('registration@example.test');
      component.sede.set('Complejo de prueba');
      component.password.set('PruebaLocal123!');
      component.passwordConfirm.set('PruebaLocal123!');
      component.terminos.set(true);
      component.onSubmit();
      expect(auth.register).not.toHaveBeenCalled();
      expect(component.feedbackVisible()).toBe(true);
      component.privacidadLeida.set(true);
      component.onSubmit();
      expect(auth.register).toHaveBeenCalledOnce();
      expect(navigate).toHaveBeenCalledWith(['/perfil'], {
        queryParams: {
          acceso: 'registro',
          regreso: role === 'dueno' ? '/registrar-sede' : '/itinerario',
        },
        replaceUrl: true,
      });
      expect(component.ownerPending()).toBe(role === 'dueno');
    });
  }
});
