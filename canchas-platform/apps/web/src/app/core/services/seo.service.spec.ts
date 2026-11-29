import { DOCUMENT } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { Meta, Title } from '@angular/platform-browser';
import { resolveDistrictFromSlug, resolveSportFromSlug } from '@shared/utils/seo-slugs';
import { beforeEach, describe, expect, it } from 'vitest';
import { SeoService } from './seo.service';

describe('SeoService y slugs SEO - Fase 11', () => {
  let seo: SeoService;
  let title: Title;
  let meta: Meta;
  let doc: Document;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    seo = TestBed.inject(SeoService);
    title = TestBed.inject(Title);
    meta = TestBed.inject(Meta);
    doc = TestBed.inject(DOCUMENT);
  });

  it('actualiza título, meta description, canonical y etiquetas Open Graph / Twitter', () => {
    seo.update({
      title: 'Canchas de Fútbol 5 en Surco | Canchero',
      description: 'Reserva canchas verificadas de Fútbol 5 en Santiago de Surco.',
      canonicalPath: '/canchas/futbol-5/surco',
    });

    expect(title.getTitle()).toBe('Canchas de Fútbol 5 en Surco | Canchero');
    expect(meta.getTag('name="description"')?.content).toContain('Santiago de Surco');
    expect(meta.getTag('property="og:url"')?.content).toBe(
      'https://canchero-iota.vercel.app/canchas/futbol-5/surco',
    );
    expect(doc.head.querySelector<HTMLLinkElement>('link[rel="canonical"]')?.href).toBe(
      'https://canchero-iota.vercel.app/canchas/futbol-5/surco',
    );
  });

  it('inserta y limpia marcado JSON-LD sin duplicados', () => {
    seo.setJsonLd('venue-sports-location', {
      '@context': 'https://schema.org',
      '@type': 'SportsActivityLocation',
      name: 'Complejo Surco',
    });

    const scripts = doc.head.querySelectorAll('script[data-seo-jsonld="venue-sports-location"]');
    expect(scripts).toHaveLength(1);
    expect(scripts[0].textContent).toContain('SportsActivityLocation');

    seo.clearJsonLd('venue-sports-location');
    expect(
      doc.head.querySelectorAll('script[data-seo-jsonld="venue-sports-location"]'),
    ).toHaveLength(0);
  });

  it('resuelve slugs amigables de deporte y distrito sin tildes', () => {
    expect(resolveSportFromSlug('futbol-5')).toEqual({
      slug: 'futbol-5',
      label: 'Fútbol 5',
      formato: 'f5',
    });
    expect(resolveDistrictFromSlug('surco', ['Miraflores', 'Santiago de Surco'])).toBe(
      'Santiago de Surco',
    );
  });
});
