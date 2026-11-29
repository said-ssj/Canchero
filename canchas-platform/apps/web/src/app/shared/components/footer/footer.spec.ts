import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { Footer } from './footer';

describe('Footer - Fase 11: 5 columnas, zonas y contacto sin datos inventados', () => {
  let fixture: ComponentFixture<Footer>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [Footer],
      providers: [provideNoopAnimations(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(Footer);
    fixture.detectChanges();
  });

  it('muestra 5 columnas incluyendo Información legal y enlaces por zona a /sedes', () => {
    const el = fixture.nativeElement as HTMLElement;
    const cols = el.querySelectorAll('.footer-column');
    expect(cols).toHaveLength(5);

    const headings = [...el.querySelectorAll('.footer-column h3')].map((h) =>
      h.textContent?.trim(),
    );
    expect(headings).toEqual(['Sedes por zona', 'Servicios', 'Información legal', 'Contacto']);

    const hrefs = [...el.querySelectorAll<HTMLAnchorElement>('.footer-column a')].map((a) =>
      a.getAttribute('href'),
    );
    expect(hrefs).toContain('/sedes?zona=lima-centro');
    expect(hrefs).toContain('/sedes?zona=lima-norte');
    expect(hrefs).toContain('/sedes?zona=lima-sur');
    expect(hrefs).toContain('/sedes?zona=callao');
    expect(hrefs).toContain('/torneos');
    expect(hrefs).toContain('/registrar-sede');
    expect(hrefs).toContain('/libro-reclamaciones');
    expect(el.querySelector('.footer-bottom nav')).toBeNull();
  });

  it('no inventa teléfono ni redes cuando no están configurados, y los muestra cuando sí existen', () => {
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).not.toContain('987 654 321');
    expect(el.textContent).not.toContain('Av. Principal 123');
    expect(el.textContent).toContain('WhatsApp oficial: por confirmar');

    fixture.componentRef.setInput('contactOverride', {
      email: 'hola@canchero.pe',
      whatsapp: '51999111222',
      address: 'Miraflores, Lima',
      instagram: 'https://instagram.com/canchero',
      facebook: '',
      tiktok: 'https://tiktok.com/@canchero',
    });
    fixture.detectChanges();

    expect(el.textContent).toContain('+51 999 111 222');
    expect(el.textContent).toContain('hola@canchero.pe');
    expect(el.textContent).toContain('Instagram');
    expect(el.textContent).toContain('TikTok');
    expect(el.textContent).not.toContain('Facebook');
  });
});
