import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { AuthService } from '@core/auth/auth.service';
import { LibroReclamacionesPage } from './libro-reclamaciones';

describe('LibroReclamacionesPage (Fase 9)', () => {
  it('muestra aviso de borrador legal, exige tutor si es menor y registra hoja con constancia', async () => {
    TestBed.configureTestingModule({
      imports: [LibroReclamacionesPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideNoopAnimations(),
        provideRouter([]),
        { provide: AuthService, useValue: { user: signal(null) } },
      ],
    });

    const fixture: ComponentFixture<LibroReclamacionesPage> =
      TestBed.createComponent(LibroReclamacionesPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Libro de Reclamaciones');
    expect(text).toContain('Ley N.° 29571');
    expect(text).toContain('pendiente de revisión legal');

    const comp = fixture.componentInstance as any;
    comp.consumidorNombres = 'Carlos Mendoza';
    comp.tipoDocumento = 'DNI';
    comp.numeroDocumento = '44556677';
    comp.domicilio = 'Av. Larco 450, Miraflores';
    comp.telefono = '987654321';
    comp.correo = 'carlos@example.com';
    comp.esMenor = true;
    comp.padreTutor = '';
    comp.descripcionBien = 'Reserva de cancha Fútbol 7';
    comp.detalle = 'Detalle suficientemente largo de la disconformidad.';
    comp.pedido = 'Solicito reprogramación sin penalidad.';

    await comp.submit();
    expect(comp.errorMessage()).toContain('padre, madre o tutor');

    comp.esMenor = false;
    const submitPromise = comp.submit();
    const req = http.expectOne((r) => r.method === 'POST' && r.url.endsWith('/claims'));
    req.flush({
      id: 'claim-1',
      codigoHoja: 'LR-2026-000001',
      fechaRegistro: '2026-11-26T05:20:00Z',
      fechaLimiteRespuesta: '2026-12-17',
      consumidorNombres: 'Carlos Mendoza',
      tipoDocumento: 'DNI',
      numeroDocumento: '44556677',
      domicilio: 'Av. Larco 450, Miraflores',
      telefono: '987654321',
      correo: 'carlos@example.com',
      esMenor: false,
      bienContratado: 'SERVICIO',
      descripcionBien: 'Reserva de cancha Fútbol 7',
      tipoHoja: 'RECLAMO',
      detalle: 'Detalle suficientemente largo de la disconformidad.',
      pedido: 'Solicito reprogramación sin penalidad.',
      estado: 'RECIBIDO',
    });
    await submitPromise;
    fixture.detectChanges();

    const afterText = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(afterText).toContain('LR-2026-000001');
    expect(afterText).toContain('2026-12-17');
    http.verify();
  });
});
