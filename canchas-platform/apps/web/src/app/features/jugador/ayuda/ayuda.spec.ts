import { DOCUMENT } from '@angular/common';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';
import { AuthService } from '@core/auth/auth.service';
import { DatabaseService } from '@core/supabase/database.service';
import { HelpCenterPage } from './ayuda';

describe('HelpCenterPage - FAQ Fase 9', () => {
  function setup() {
    TestBed.configureTestingModule({
      imports: [HelpCenterPage],
      providers: [
        provideRouter([]),
        provideNoopAnimations(),
        { provide: AuthService, useValue: { isOwner: () => false, isLoggedIn: () => false } },
        { provide: DatabaseService, useValue: { fetchMyBookings: vi.fn().mockResolvedValue([]) } },
      ],
    });
    const fixture: ComponentFixture<HelpCenterPage> = TestBed.createComponent(HelpCenterPage);
    fixture.detectChanges();
    const doc = TestBed.inject(DOCUMENT);
    return { fixture, doc };
  }

  it('renderiza las 7 preguntas requeridas en MatExpansionPanel y la política de lluvia acordada', () => {
    const { fixture } = setup();
    const el = fixture.nativeElement as HTMLElement;
    const panels = el.querySelectorAll('mat-expansion-panel');
    expect(panels.length).toBeGreaterThanOrEqual(7);

    const text = el.textContent ?? '';
    expect(text).toContain('¿Cómo pago y qué medios aceptan?');
    expect(text).toContain('¿Puedo cancelar o reprogramar? ¿Hasta cuándo?');
    expect(text).toContain('¿Qué pasa si llueve?');
    expect(text).toContain('¿Cómo sé que la cancha es real?');
    expect(text).toContain('¿Qué pasa si llego y no me dejan entrar?');
    expect(text).toContain('¿Cómo registro mi cancha y cuánto cuesta?');
    expect(text).toContain('¿Cuándo me devuelven el dinero?');

    // Política de lluvia completa y honesta sin número ficticio
    expect(text).toContain('se reprograma sin penalidad');
    expect(text).toContain('pagas solo la diferencia');
    expect(text).toContain('ubicación y horario de la cancha');
    expect(text).toContain('no cancela ni devuelve dinero automáticamente');
    expect(text).not.toContain('987 654 321');
    expect(text).not.toContain('987654321');
  });

  it('inyecta FAQPage JSON-LD válido en document.head y filtra preguntas por búsqueda', () => {
    const { fixture, doc } = setup();
    const schemaScript = doc.head.querySelector('script[data-canchero-schema="faq"]');
    expect(schemaScript).toBeTruthy();

    const parsed = JSON.parse(schemaScript!.textContent || '{}');
    expect(parsed['@type']).toBe('FAQPage');
    expect(parsed.mainEntity.length).toBeGreaterThanOrEqual(7);

    fixture.componentInstance['searchQuery'].set('lluvia');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('mat-expansion-panel').length).toBe(2);

    fixture.componentInstance['searchQuery'].set('pronóstico');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('mat-expansion-panel').length).toBe(1);

    fixture.destroy();
    expect(doc.head.querySelector('script[data-canchero-schema="faq"]')).toBeNull();
  });
});
