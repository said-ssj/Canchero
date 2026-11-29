import { VenuePreferences } from '@core/services/venue-preferences.service';
import {
  ALL_ALERT_TYPES,
  VenueAlertsService,
  type VenueSubscription,
} from '@core/services/venue-alerts.service';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { describe, expect, it, beforeEach, vi } from 'vitest';
import { Sedes } from './sedes';
import { DatabaseService } from '@core/supabase/database.service';
import { CourtFilterService } from '@core/services/court-filter.service';
import { MapsService } from '@core/services/maps.service';
import type { Venue } from '@shared/models/venue.model';

describe('Sedes Component - Fase 7: Diseño y Verificación Integral', () => {
  let fixture: ComponentFixture<Sedes>;
  let component: Sedes;

  const catalogLoadingSignal = signal(false);
  const catalogErrorSignal = signal(false);

  const mockVenues: Venue[] = [
    {
      id: 'venue-10',
      nombre: 'Complejo Deportivo Norte',
      ciudad: 'Lima',
      distrito: 'Los Olivos',
      direccion: 'Av. Las Palmeras 1234',
      rating: 4.8,
      precioBase: 90,
      favorita: false,
      fotos: ['https://example.com/norte.jpg'],
      amenidades: ['Estacionamiento', 'Vestuarios', 'Iluminación'],
      canchas: [
        {
          id: 'court-101',
          id_cancha: 101,
          id_sede: 10,
          nombre: 'Cancha 1 Sintética',
          tipo: 'Fútbol 7',
          formato: 'Fútbol 7',
          superficie: 'Grass Sintético',
          cobertura: 'Techada',
          precioHora: 90,
          disponible: true,
        },
      ],
    },
    {
      id: 'venue-20',
      nombre: 'Arena Gol Sur',
      ciudad: 'Lima',
      distrito: 'Surco',
      direccion: 'Av. Benavides 4567',
      rating: 4.6,
      precioBase: 140,
      favorita: true,
      fotos: [],
      amenidades: ['Cafetería', 'Tribuna'],
      canchas: [
        {
          id: 'court-202',
          id_cancha: 202,
          id_sede: 20,
          nombre: 'Cancha Central Sur',
          tipo: 'Fútbol 7',
          formato: 'Fútbol 7',
          superficie: 'Grass Sintético',
          cobertura: 'Al Aire Libre',
          precioHora: 140,
          disponible: false,
        },
      ],
    },
  ];

  const queryParams$ = new BehaviorSubject(convertToParamMap({}));

  const mockDatabaseService = {
    catalogLoading: catalogLoadingSignal,
    catalogError: catalogErrorSignal,
    refreshCatalogo: vi.fn(),
    getVenuesPublicos: vi.fn(() => mockVenues),
    fetchAvailableVenueIds: vi.fn(async () => new Set(['venue-10', 'venue-20'])),
  };

  const mockMapsService = {
    getGoogleMapsDirectionsUrl: vi.fn(
      (lat: number, lng: number) => `https://maps.google.com/?daddr=${lat},${lng}`,
    ),
  };

  const mockSubscriptions = signal(new Map<string, VenueSubscription>());
  const mockVenueAlerts = {
    subscriptions: mockSubscriptions,
    busyVenues: signal(new Set<string>()),
    isVenueSubscribed: (id: string | number) => {
      const sub = mockSubscriptions().get(String(id));
      return !!sub && sub.activa && sub.tipos.length > 0;
    },
    subscriptionFor: (id: string | number) => mockSubscriptions().get(String(id)),
    isVenueBusy: () => false,
    requireLoginOrRedirect: vi.fn(() => true),
    toggleVenueBell: vi.fn(async (venue: { id: string; nombre: string }) => {
      const cur = mockSubscriptions().get(venue.id);
      const nextActive = !(cur?.activa ?? false);
      const next = new Map(mockSubscriptions());
      next.set(venue.id, {
        id: `sub-${venue.id}`,
        sedeId: Number(venue.id) || 10,
        sedeNombre: venue.nombre,
        distrito: '',
        ciudad: '',
        tipos: [...ALL_ALERT_TYPES],
        canal: 'in_app',
        activa: nextActive,
      });
      mockSubscriptions.set(next);
      return nextActive ? 'activated' : 'deactivated';
    }),
  };

  beforeEach(async () => {
    vi.clearAllMocks();
    mockSubscriptions.set(new Map());
    queryParams$.next(convertToParamMap({}));
    catalogLoadingSignal.set(false);
    catalogErrorSignal.set(false);
    mockDatabaseService.getVenuesPublicos.mockReturnValue(mockVenues);
    mockDatabaseService.fetchAvailableVenueIds.mockResolvedValue(new Set(['venue-10', 'venue-20']));

    await TestBed.configureTestingModule({
      imports: [Sedes],
      providers: [
        {
          provide: VenuePreferences,
          useFactory: () => {
            const favorites = signal(new Set<string>(['venue-20'])),
              alerts = signal(new Set<string>());
            return {
              favorites,
              alerts,
              busy: signal(new Set<string>()),
              loading: signal(false),
              error: signal(''),
              load: vi.fn(),
              toggleFavorite: async (id: string) => {
                favorites.update((s) => {
                  const n = new Set(s);
                  n.has(id) ? n.delete(id) : n.add(id);
                  return n;
                });
                return true;
              },
              toggleAlert: (id: string) => {
                alerts.update((s) => {
                  const n = new Set(s);
                  n.has(id) ? n.delete(id) : n.add(id);
                  return n;
                });
                return true;
              },
            };
          },
        },
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            queryParamMap: queryParams$.asObservable(),
            snapshot: { queryParamMap: queryParams$.value },
          },
        },
        { provide: DatabaseService, useValue: mockDatabaseService },
        { provide: MapsService, useValue: mockMapsService },
        { provide: VenueAlertsService, useValue: mockVenueAlerts },
        CourtFilterService,
      ],
    }).compileComponents();
  });

  function createComponent(): void {
    fixture = TestBed.createComponent(Sedes);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  it('Caso 1: Carga asíncrona del catálogo muestra skeletons estáticos y no emite falso vacío', () => {
    catalogLoadingSignal.set(true);
    mockDatabaseService.getVenuesPublicos.mockReturnValue([]);
    createComponent();

    expect(component['isLoading']()).toBe(true);
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('[aria-busy="true"]')).toBeTruthy();
    expect(element.querySelectorAll('.public-venue.venue-skeleton')).toHaveLength(3);
    expect(element.querySelectorAll('.venue-skeleton.is-list')).toHaveLength(3);
    expect(element.querySelector('.catalog-loading-status')?.textContent).toContain(
      'Cargando sedes',
    );
    expect(element.querySelector('mat-spinner')).toBeNull();
    expect(element.textContent).not.toContain('No encontramos sedes');
  });

  it('distingue un catálogo vacío verificado de un error de conexión y permite recuperar la carga', () => {
    mockDatabaseService.getVenuesPublicos.mockReturnValue([]);
    catalogErrorSignal.set(true);
    createComponent();
    expect(fixture.nativeElement.querySelector('.catalog-error[role="alert"]')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.results-empty')).toBeNull();
    fixture.nativeElement.querySelector('.catalog-error button').click();
    expect(mockDatabaseService.refreshCatalogo).toHaveBeenCalledOnce();
    catalogErrorSignal.set(false);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Aún no hay sedes verificadas publicadas');
    expect(fixture.nativeElement.querySelector('.catalog-error')).toBeNull();
  });

  it('muestra opciones reales de Ica y exige que los filtros coincidan en una sola cancha', () => {
    const first = {
      ...mockVenues[0].canchas[0],
      nombre: 'Cancha 5',
      formato: 'Fútbol 6',
      cobertura: 'Al Aire Libre',
      equipamiento: ['Con Iluminación'],
    };
    const second = {
      ...first,
      id: 'court-102',
      formato: 'Fútbol 11',
      cobertura: 'Techada',
      superficie: 'Losa Deportiva',
      equipamiento: ['Con Malla'],
    };
    mockDatabaseService.getVenuesPublicos.mockReturnValue([
      { ...mockVenues[0], distrito: 'Ica', ciudad: 'Ica', canchas: [first, second] },
      mockVenues[1],
    ]);
    createComponent();
    const facetOf = (id: string) => id.replace('Select', '') as 'formato';
    const select = (id: string, value: string) => {
      if (id === 'districtSelect') component['onDistritoChange'](value);
      else component['changeCourtFilter'](facetOf(id), value);
      fixture.detectChanges();
    };
    const options = (id: string) =>
      component['courtOptions']()[facetOf(id)].map((option: { value: string }) => option.value);
    select('formatoSelect', 'f7');
    select('districtSelect', 'Ica');
    expect(options('formatoSelect')).toEqual(['all', 'f6', 'f11']);
    expect(component['courtFilters'].formato()).toBe('all');
    expect(options('superficieSelect')).toEqual(['all', 'sintetico', 'losa']);
    expect(options('coberturaSelect')).toEqual(['all', 'aire-libre', 'techada']);
    expect(options('equipamientoSelect')).toEqual(['all', 'iluminacion', 'malla']);
    select('formatoSelect', 'f6');
    expect(options('formatoSelect')).toEqual(['all', 'f6', 'f11']);
    expect(options('coberturaSelect')).toEqual(['all', 'aire-libre']);
    expect(options('equipamientoSelect')).toEqual(['all', 'iluminacion']);
    expect(component['filteredVenues']()).toHaveLength(1);
  });

  it('conserva las tarjetas al actualizar y permite reintentar si falla el catálogo', () => {
    catalogLoadingSignal.set(true);
    createComponent();
    expect(fixture.nativeElement.querySelectorAll('.public-venue')).toHaveLength(2);
    expect(fixture.nativeElement.querySelector('.venue-skeleton')).toBeNull();
    catalogLoadingSignal.set(false);
    catalogErrorSignal.set(true);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('No pudimos actualizar las sedes');
    fixture.nativeElement.querySelector('.catalog-error button').click();
    expect(mockDatabaseService.refreshCatalogo).toHaveBeenCalledOnce();
  });

  it('Caso 2: Una vez cargado el catálogo, renderiza las tarjetas de sede con sus atributos reales', () => {
    catalogLoadingSignal.set(false);
    createComponent();

    expect(component['isLoading']()).toBe(false);
    expect(component['filteredVenues']().length).toBe(2);

    const text = fixture.nativeElement.textContent;
    expect(text).toContain('Complejo Deportivo Norte');
    expect(text).toContain('Arena Gol Sur');
    expect(text).toContain('Los Olivos, Lima');
    expect(text).toContain('1 canchas libres');
  });

  it('Caso 3: Filtro por ciudad y distrito actualiza reactivamente la lista de sedes', () => {
    createComponent();

    component['ciudad'].set('Lima');
    component['distrito'].set('Surco');
    fixture.detectChanges();

    const filtered = component['filteredVenues']();
    expect(filtered.length).toBe(1);
    expect(filtered[0].nombre).toBe('Arena Gol Sur');
  });

  it('Caso 4: Búsqueda por texto filtra por nombre, distrito o amenidad', () => {
    createComponent();

    component['busqueda'].set('Palmeras');
    fixture.detectChanges();

    const filtered = component['filteredVenues']();
    expect(filtered.length).toBe(1);
    expect(filtered[0].nombre).toBe('Complejo Deportivo Norte');
  });

  it('Caso 5: Pestaña "Mis Favoritas" filtra las sedes marcadas y botón favorito conmuta estado', async () => {
    createComponent();

    // venue-20 iniciaba con favorita=true
    expect(component['favorites']().has('venue-20')).toBe(true);
    expect(component['countFav']()).toBe(1);

    component['selectView']('fav');
    fixture.detectChanges();

    expect(component['filteredVenues']().length).toBe(1);
    expect(component['filteredVenues']()[0].id).toBe('venue-20');

    // Conmuta favorito de venue-10
    const mockEvent = { stopPropagation: vi.fn() } as unknown as Event;
    await component['toggleFav'](mockEvent, 'venue-10');
    fixture.detectChanges();

    expect(component['favorites']().has('venue-10')).toBe(true);
    expect(component['countFav']()).toBe(2);
  });

  it('Caso 6: La campana por sede está habilitada, actualiza optimísticamente aria-pressed y llama toggleVenueBell', async () => {
    createComponent();

    const alertButtons = fixture.nativeElement.querySelectorAll(
      '.alert-btn',
    ) as NodeListOf<HTMLButtonElement>;
    expect(alertButtons.length).toBeGreaterThan(0);
    const firstBtn = alertButtons[0];
    expect(firstBtn.disabled).toBe(false);
    expect(firstBtn.getAttribute('aria-pressed')).toBe('false');
    expect(firstBtn.getAttribute('aria-label')).toContain('Activar campanita');

    firstBtn.click();
    await Promise.resolve();
    fixture.detectChanges();

    expect(mockVenueAlerts.toggleVenueBell).toHaveBeenCalledOnce();
    expect(firstBtn.getAttribute('aria-pressed')).toBe('true');
  });

  it('Caso 7: Fallback de imagen previene imágenes rotas ante fotos faltantes o errores de carga', () => {
    createComponent();

    const mockImg = document.createElement('img');
    mockImg.src = 'https://broken.example.com/foto.jpg';
    const mockErrorEvent = { target: mockImg } as unknown as Event;

    component['onImgError'](mockErrorEvent);
    expect(mockImg.getAttribute('src')).toBe(component['fallbackVenueImg']);
    component['onImgError'](mockErrorEvent);
    expect(mockImg.getAttribute('src')).toBe(component['fallbackVenueImg']);
  });

  it('muestra las acciones de favoritos habilitadas al cargar la cuenta', () => {
    createComponent();
    const buttons = fixture.nativeElement.querySelectorAll(
      '.fav-btn',
    ) as NodeListOf<HTMLButtonElement>;
    expect(buttons.length).toBe(2);
    buttons.forEach((button) => expect(button.disabled).toBe(false));
  });

  it('no inventa una ruta para sedes sin coordenadas validas', () => {
    createComponent();
    expect(component['hasVenueCoordinates'](mockVenues[0])).toBe(false);
    expect(
      component['hasVenueCoordinates']({ ...mockVenues[0], latitud: -14, longitud: -75 }),
    ).toBe(true);
    expect(
      component['hasVenueCoordinates']({ ...mockVenues[0], latitud: 100, longitud: -75 }),
    ).toBe(false);
    const route = fixture.nativeElement.querySelector(
      '.venue-body button[aria-label="La sede no tiene una ubicación registrada"]',
    ) as HTMLButtonElement;
    expect(route.disabled).toBe(true);
  });

  it('Caso 8: Búsqueda sin coincidencias muestra estado de búsqueda vacía con botón para restablecer', () => {
    createComponent();

    component['busqueda'].set('TextoQueNoExisteEnNingunLado999');
    fixture.detectChanges();

    expect(component['filteredVenues']().length).toBe(0);
    const text = fixture.nativeElement.textContent;
    expect(text).toContain('No encontramos sedes para «TextoQueNoExisteEnNingunLado999»');

    // Restablecer filtros
    component['resetFilters']();
    fixture.detectChanges();

    expect(component['filteredVenues']().length).toBe(2);
    expect(component['busqueda']()).toBe('');
  });

  it('hidrata filtros de distrito, deporte, fecha y hora desde queryParams y filtra por disponibilidad real', async () => {
    mockDatabaseService.fetchAvailableVenueIds.mockResolvedValue(new Set(['venue-10']));
    queryParams$.next(
      convertToParamMap({
        distrito: 'Los Olivos',
        deporte: 'Fútbol 7',
        fecha: '2026-11-26',
        hora: '19:00',
      }),
    );
    createComponent();
    await new Promise((r) => setTimeout(r, 0));
    fixture.detectChanges();

    expect(component['distrito']()).toBe('Los Olivos');
    expect(component['courtFilters'].formato()).toBe('f7');
    expect(component['fecha']()).toBe('2026-11-26');
    expect(component['hora']()).toBe('19:00');
    expect(mockDatabaseService.fetchAvailableVenueIds).toHaveBeenCalledWith('2026-11-26', '19:00');
    expect(component['filteredVenues']().map((v) => v.id)).toEqual(['venue-10']);
  });

  it('permite cambiar a vista Mapa y filtrar por parámetro zona en la URL', async () => {
    queryParams$.next(convertToParamMap({ zona: 'lima-norte', vista: 'mapa' }));
    createComponent();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component['layoutMode']()).toBe('map');
    expect(component['filteredVenues']().map((v) => v.id)).toEqual(['venue-10']);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-venues-explorer-map'),
    ).toBeTruthy();
  });

  it('muestra chip removible de zona al filtrar por lima-norte', async () => {
    queryParams$.next(convertToParamMap({ zona: 'lima-norte' }));
    createComponent();
    await fixture.whenStable();
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Zona: Lima Norte');
  });
});
