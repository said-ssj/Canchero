import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter, Router } from '@angular/router';
import { describe, expect, it, beforeEach, vi } from 'vitest';
import {
  PublicSocialProofService,
  type PublicSocialProofStats,
} from '@core/services/public-social-proof.service';
import { DatabaseService } from '@core/supabase/database.service';
import type { Venue } from '@shared/models/venue.model';
import { Home } from './home';

describe('Home - Fase 4: Sedes destacadas y buscador rápido en el hero', () => {
  let fixture: ComponentFixture<Home>;
  let router: Router;

  const catalogLoading = signal(false);
  const catalogError = signal(false);
  const mockVenues = signal<Venue[]>([]);
  const mockSocialStats = signal<PublicSocialProofStats | null>(null);

  const verifiedHighNoToday: Venue = {
    id: '2',
    nombre: 'Arena Top Sin Hoy',
    ciudad: 'Lima',
    distrito: 'Miraflores',
    direccion: 'Av. Pardo 100',
    rating: 4.9,
    resenasCount: 18,
    disponibleHoy: false,
    horariosLibresHoy: 0,
    verificada: true,
    estadoVerificacion: 'VERIFICADA',
    precioBase: 120,
    fotos: ['https://example.com/arena-top.jpg'],
    amenidades: ['Grass Sintético'],
    canchas: [
      {
        id: '201',
        nombre: 'Cancha A',
        tipo: 'Fútbol 7',
        formato: 'Fútbol 7',
        superficie: 'Grass Sintético',
        cobertura: 'Techada',
        precioHora: 120,
        disponible: true,
      },
    ],
  };

  const verifiedBestCombined: Venue = {
    id: '1',
    nombre: 'Complejo San Isidro',
    ciudad: 'Lima',
    distrito: 'San Isidro',
    direccion: 'Av. Navarrete 500',
    rating: 4.7,
    resenasCount: 12,
    disponibleHoy: true,
    horariosLibresHoy: 5,
    verificada: true,
    estadoVerificacion: 'VERIFICADA',
    precioBase: 95,
    fotos: ['https://example.com/san-isidro.jpg'],
    amenidades: ['Estacionamiento'],
    canchas: [
      {
        id: '101',
        nombre: 'Cancha 1',
        tipo: 'Fútbol 7',
        formato: 'Fútbol 7',
        superficie: 'Grass Sintético',
        cobertura: 'Al Aire Libre',
        precioHora: 95,
        disponible: true,
      },
      {
        id: '102',
        nombre: 'Cancha 2',
        tipo: 'Vóley',
        formato: 'Vóley',
        superficie: 'Losa',
        cobertura: 'Techada',
        precioHora: 75,
        disponible: true,
      },
    ],
  };

  const verifiedNoReviews: Venue = {
    id: '3',
    nombre: 'Cancha Nueva Verificada',
    ciudad: 'Ica',
    distrito: 'Ica',
    direccion: 'Calle Sol 200',
    rating: 0,
    resenasCount: 0,
    disponibleHoy: true,
    horariosLibresHoy: 4,
    verificada: true,
    estadoVerificacion: 'VERIFICADA',
    precioBase: 80,
    fotos: [],
    amenidades: [],
    canchas: [
      {
        id: '301',
        nombre: 'Cancha 1',
        tipo: 'Fútbol 5',
        formato: 'Fútbol 5',
        superficie: 'Grass Sintético',
        cobertura: 'Al Aire Libre',
        precioHora: 80,
        disponible: true,
      },
    ],
  };

  const unverifiedVenue: Venue = {
    id: '99',
    nombre: 'Sede No Verificada Oculta',
    ciudad: 'Lima',
    distrito: 'Surco',
    direccion: 'Av. Surco 99',
    rating: 5,
    resenasCount: 50,
    disponibleHoy: true,
    horariosLibresHoy: 8,
    verificada: false,
    estadoVerificacion: 'EN_REVISION',
    precioBase: 60,
    fotos: [],
    amenidades: [],
    canchas: [
      {
        id: '991',
        nombre: 'Cancha 1',
        tipo: 'Fútbol 7',
        formato: 'Fútbol 7',
        superficie: 'Grass Sintético',
        cobertura: 'Al Aire Libre',
        precioHora: 60,
        disponible: true,
      },
    ],
  };

  const mockDb = {
    catalogLoading,
    catalogError,
    refreshCatalogo: vi.fn(),
    getVenuesPublicos: vi.fn(() => mockVenues()),
  };

  const mockSocialProof = {
    stats: mockSocialStats,
    loading: signal(false),
    loaded: signal(true),
    load: vi.fn(async () => mockSocialStats()),
  };

  beforeEach(async () => {
    vi.clearAllMocks();
    if (typeof globalThis.IntersectionObserver === 'undefined') {
      globalThis.IntersectionObserver = class {
        observe() {}
        unobserve() {}
        disconnect() {}
        takeRecords() {
          return [];
        }
      } as unknown as typeof IntersectionObserver;
    }
    catalogLoading.set(false);
    catalogError.set(false);
    mockVenues.set([]);
    mockSocialStats.set(null);

    await TestBed.configureTestingModule({
      imports: [Home],
      providers: [
        provideRouter([]),
        provideNoopAnimations(),
        { provide: DatabaseService, useValue: mockDb },
        { provide: PublicSocialProofService, useValue: mockSocialProof },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(Home);
    router = TestBed.inject(Router);
  });

  it('muestra skeleton de carga sin emitir estado vacío mientras carga el catálogo', () => {
    catalogLoading.set(true);
    mockVenues.set([]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('.featured-card-skeleton')).toHaveLength(3);
    expect(el.textContent).not.toContain('Aún no hay sedes verificadas disponibles');
  });

  it('muestra estado vacío cuando no hay sedes verificadas y oculta sedes sin verificar', () => {
    catalogLoading.set(false);
    mockVenues.set([unverifiedVenue]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Aún no hay sedes verificadas disponibles');
    expect(el.textContent).not.toContain('Sede No Verificada Oculta');
  });

  it('renderiza solo sedes verificadas en MatCard ordenadas por calificación y disponibilidad hoy', () => {
    mockVenues.set([verifiedNoReviews, verifiedHighNoToday, unverifiedVenue, verifiedBestCombined]);
    fixture.detectChanges();

    const cards = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('mat-card.featured-card'),
    );
    expect(cards).toHaveLength(3);

    const titles = cards.map((card) =>
      card.querySelector('.featured-venue-name')?.textContent?.trim(),
    );
    expect(titles).toEqual(['Complejo San Isidro', 'Arena Top Sin Hoy', 'Cancha Nueva Verificada']);

    const fullText = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(fullText).not.toContain('Sede No Verificada Oculta');
    expect(fullText).toContain('Verificada');
    expect(fullText).toMatch(/desde\s*S\/\s*95\/hora/);
    expect(fullText).toContain('4.7');
    expect(fullText).toContain('(12 reseñas)');
    expect(fullText).toContain('Sin reseñas aún');
    expect(fullText).toContain('Reservar');
    expect(fullText).toContain('Ver todas las sedes');
  });

  it('navega a /sedes con distrito, deporte, formato, fecha y hora desde el buscador rápido del hero', () => {
    mockVenues.set([verifiedBestCombined]);
    fixture.detectChanges();

    const navSpy = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    fixture.componentInstance['searchDistrito'].set('San Isidro');
    fixture.componentInstance['searchDeporte'].set('Fútbol 7');
    fixture.componentInstance['searchFecha'].set(new Date(2026, 10, 26));
    fixture.componentInstance['searchHora'].set('19:00');
    fixture.componentInstance['submitQuickSearch']();

    expect(navSpy).toHaveBeenCalledWith(['/sedes'], {
      queryParams: {
        distrito: 'San Isidro',
        deporte: 'Fútbol 7',
        formato: 'f7',
        fecha: '2026-11-26',
        hora: '19:00',
      },
    });
  });

  it('renderiza la sección Cómo funciona con 3 pasos numerados, conectores y CTA Empieza ahora', () => {
    mockVenues.set([]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const stepCards = Array.from(el.querySelectorAll('mat-card.step-card'));
    expect(stepCards).toHaveLength(3);

    const stepTitles = stepCards.map((c) => c.querySelector('.step-title')?.textContent?.trim());
    expect(stepTitles).toEqual(['Busca', 'Reserva', 'Paga y juega']);

    const numbers = stepCards.map((c) => c.querySelector('.step-number')?.textContent?.trim());
    expect(numbers).toEqual(['1', '2', '3']);

    expect(el.querySelectorAll('.step-connector')).toHaveLength(2);
    expect(el.textContent).toContain('Mercado Pago');

    const cta = el.querySelector('a.how-it-works-cta') as HTMLAnchorElement | null;
    expect(cta?.textContent).toContain('Empieza ahora');
    expect(cta?.getAttribute('href')).toBe('/sedes');
  });

  it('renderiza los 6 beneficios veraces con regla de cancelación 24h y enlace al Centro de Ayuda', () => {
    mockVenues.set([]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const benefitCards = Array.from(el.querySelectorAll('mat-card.benefit-card'));
    expect(benefitCards).toHaveLength(6);

    const benefitTitles = benefitCards.map((c) =>
      c.querySelector('.benefit-title')?.textContent?.trim(),
    );
    expect(benefitTitles).toEqual([
      'Canchas verificadas',
      'Pago seguro',
      'Confirmación inmediata',
      'Precios transparentes',
      'Cancelación flexible',
      'Soporte por WhatsApp',
    ]);

    const text = el.textContent ?? '';
    expect(text).toContain('La reserva se confirma al verificar la aprobación de Mercado Pago.');
    expect(text).toContain('24 horas antes del partido');
    expect(text).not.toContain('987654321');

    const supportLink = el.querySelector('a.benefit-link') as HTMLAnchorElement | null;
    expect(supportLink?.getAttribute('href')).toBe('/ayuda');
  });

  it('muestra la campanita de alertas por sede en cada tarjeta destacada con aria-label accesible', () => {
    mockVenues.set([verifiedBestCombined, verifiedHighNoToday]);
    fixture.detectChanges();

    const bells = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll(
        'app-venue-alert-bell button.alert-btn',
      ),
    ) as HTMLButtonElement[];
    expect(bells).toHaveLength(2);
    expect(bells[0].disabled).toBe(false);
    expect(bells[0].getAttribute('aria-label')).toContain('Complejo San Isidro');
  });

  it('muestra solo deportes con sedes disponibles y enlaces filtrados a /sedes', () => {
    mockVenues.set([verifiedBestCombined, verifiedHighNoToday, verifiedNoReviews]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const sportCards = Array.from(el.querySelectorAll<HTMLAnchorElement>('a.sport-chip-card'));
    const labels = sportCards.map((c) => c.querySelector('.sport-chip-title')?.textContent?.trim());

    expect(labels).toEqual(['Fútbol 5', 'Fútbol 7', 'Vóley']);
    expect(el.textContent).not.toContain('Pádel');
    expect(el.textContent).not.toContain('Básquet');

    const futbol7Href = sportCards[1].getAttribute('href') ?? '';
    expect(futbol7Href).toContain('/sedes');
    expect(futbol7Href).toContain('formato=f7');
  });

  it('muestra prueba social honesta en etapa inicial, oculta testimonios vacíos y cambia a contadores en growth', () => {
    mockVenues.set([]);
    fixture.detectChanges();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.social-proof-section'),
    ).toBeNull();

    mockVenues.set([verifiedBestCombined, verifiedHighNoToday]);
    mockSocialStats.set({
      stage: 'early',
      verifiedVenues: 2,
      verifiedCourts: 3,
      verifiedVenuesLima: 2,
      verifiedCourtsLima: 3,
      completedBookings: 12,
      registeredPlayers: 18,
      verifiedReviews: 4,
      testimonials: [],
    });
    fixture.detectChanges();

    const earlyEl = fixture.nativeElement as HTMLElement;
    expect(earlyEl.textContent).toContain('Estamos empezando con 3 canchas verificadas en Lima');
    expect(earlyEl.textContent).toContain('Reseñas verificadas:');
    expect(earlyEl.querySelector('.testimonials-grid')).toBeNull();

    mockSocialStats.set({
      stage: 'growth',
      verifiedVenues: 14,
      verifiedCourts: 28,
      verifiedVenuesLima: 11,
      verifiedCourtsLima: 22,
      completedBookings: 185,
      registeredPlayers: 420,
      verifiedReviews: 64,
      testimonials: [],
    });
    fixture.detectChanges();

    const growthEl = fixture.nativeElement as HTMLElement;
    expect(growthEl.textContent).toContain('185');
    expect(growthEl.textContent).toContain('Reservas realizadas');
    expect(growthEl.textContent).toContain('420');
    expect(growthEl.textContent).toContain('Jugadores registrados');
  });

  it('muestra la sección de mapa interactivo en Home solo cuando existen sedes con coordenadas válidas', () => {
    mockVenues.set([verifiedBestCombined]);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).querySelector('.map-section')).toBeNull();

    mockVenues.set([
      {
        ...verifiedBestCombined,
        latitud: -12.0965,
        longitud: -77.0285,
      },
    ]);
    fixture.detectChanges();
    const mapSection = (fixture.nativeElement as HTMLElement).querySelector('.map-section');
    expect(mapSection).toBeTruthy();
    expect(mapSection?.textContent).toContain('Explora sedes en el mapa');
  });

  it('muestra la sección CTA Registra tu complejo con enlace al flujo /registrar-sede', () => {
    mockVenues.set([]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const section = el.querySelector('.owner-cta-section');
    expect(section).toBeTruthy();
    expect(section?.textContent).toContain('¿Tienes una cancha? Únete y recibe más reservas');
    const cta = section?.querySelector<HTMLAnchorElement>('a.owner-cta-btn');
    expect(cta?.getAttribute('href')).toBe('/registrar-sede');
  });
});
