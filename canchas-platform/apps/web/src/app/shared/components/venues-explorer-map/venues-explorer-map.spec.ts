import { ApproximateLocation } from '@core/services/approximate-location.service';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import type { Venue } from '@shared/models/venue.model';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { LEAFLET_LOADER, VenuesExplorerMap } from './venues-explorer-map';

describe('VenuesExplorerMap - Fase 10: Mapa interactivo OSM con filtro por zona', () => {
  let fixture: ComponentFixture<VenuesExplorerMap>;

  const mockFitBounds = vi.fn();
  const mockSetView = vi.fn();
  const mockAddTo = vi.fn();
  const mockTileLayer = vi.fn((_url: string, _opts?: unknown) => ({ addTo: mockAddTo }));
  const mockMarker = vi.fn((_coords: [number, number], _opts?: unknown) => ({
    setIcon: vi.fn(),
    bindPopup: vi.fn().mockReturnThis(),
    addTo: vi.fn(),
  }));

  let currentZoom = 12;
  let zoomEnd: () => void = () => {};
  const zoomIn = vi.fn();
  const zoomOut = vi.fn();
  const mockLeafletApi = {
    map: vi.fn(() => ({
      on: vi.fn((_event: string, callback: () => void) => {
        zoomEnd = callback;
      }),
      getZoom: () => currentZoom,
      zoomIn,
      zoomOut,
      setView: mockSetView,
      fitBounds: mockFitBounds,
      invalidateSize: vi.fn(),
      remove: vi.fn(),
    })),
    tileLayer: mockTileLayer,
    layerGroup: vi.fn(() => ({
      addTo: vi.fn().mockReturnThis(),
      clearLayers: vi.fn(),
    })),
    divIcon: vi.fn((opts) => opts),
    marker: mockMarker,
    latLngBounds: vi.fn((coords) => coords),
  };

  const sampleVenues: Venue[] = [
    {
      id: '1',
      nombre: 'Complejo San Isidro',
      ciudad: 'Lima',
      distrito: 'San Isidro',
      direccion: 'Av. Navarrete 100',
      latitud: -12.0965,
      longitud: -77.0285,
      rating: 4.8,
      precioBase: 110,
      fotos: [],
      amenidades: [],
      verificada: true,
      canchas: [
        {
          id: '101',
          nombre: 'Cancha 1',
          tipo: 'Fútbol 7',
          formato: 'Fútbol 7',
          superficie: 'Grass Sintético',
          cobertura: 'Techada',
          precioHora: 110,
          disponible: true,
        },
      ],
    },
    {
      id: '2',
      nombre: 'Arena Los Olivos',
      ciudad: 'Lima',
      distrito: 'Los Olivos',
      direccion: 'Av. Palmeras 200',
      latitud: -11.9885,
      longitud: -77.0685,
      rating: 4.6,
      precioBase: 85,
      fotos: [],
      amenidades: [],
      verificada: true,
      canchas: [
        {
          id: '201',
          nombre: 'Cancha Norte',
          tipo: 'Fútbol 5',
          formato: 'Fútbol 5',
          superficie: 'Grass Sintético',
          cobertura: 'Al Aire Libre',
          precioHora: 85,
          disponible: true,
        },
      ],
    },
    {
      id: '3',
      nombre: 'Sede Sin Coordenadas',
      ciudad: 'Lima',
      distrito: 'Chorrillos',
      direccion: 'Av. Huaylas 300',
      rating: 4.5,
      precioBase: 90,
      fotos: [],
      amenidades: [],
      verificada: true,
      canchas: [],
    },
  ];

  const inputVenues = signal<Venue[]>(sampleVenues);

  beforeEach(async () => {
    vi.clearAllMocks();
    currentZoom = 12;
    inputVenues.set(sampleVenues);
    await TestBed.configureTestingModule({
      imports: [VenuesExplorerMap],
      providers: [
        provideNoopAnimations(),
        provideRouter([]),
        { provide: LEAFLET_LOADER, useValue: async () => mockLeafletApi },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(VenuesExplorerMap);
    fixture.componentRef.setInput('venues', inputVenues());
    fixture.detectChanges();
    await Promise.resolve();
    await fixture.whenStable();
  });

  it('muestra únicamente sedes con coordenadas válidas, usa OpenStreetMap y genera chips por zona', () => {
    const el = fixture.nativeElement as HTMLElement;
    const zoneButtons = [...el.querySelectorAll('.zone-chip-btn')].map((btn) => ({
      label: btn.querySelector('.zone-label')?.textContent?.trim(),
      count: btn.querySelector('.zone-count')?.textContent?.trim(),
    }));

    expect(zoneButtons).toEqual([
      { label: 'Todas las zonas', count: '2' },
      { label: 'Lima Centro', count: '1' },
      { label: 'Lima Norte', count: '1' },
    ]);
    expect(el.querySelector('.map-count-note')?.textContent).toContain('2 sedes en el mapa');
    expect(mockTileLayer).toHaveBeenCalledWith(
      'https://tile.openstreetmap.org/{z}/{x}/{y}.png',
      expect.objectContaining({ maxZoom: 19 }),
    );
    expect(mockMarker).toHaveBeenCalledTimes(2);
  });

  it('recomienda sedes y centra el mapa por zona sin solicitar ubicación automáticamente', async () => {
    const location = TestBed.inject(ApproximateLocation);
    const request = vi.spyOn(location, 'request');
    expect(request).not.toHaveBeenCalled();
    location.area.set({ latitude: -12, longitude: -77, radiusKm: 15 });
    fixture.detectChanges();
    TestBed.flushEffects();
    await fixture.whenStable();
    const recommendations = fixture.nativeElement.querySelector('.nearby-venues');
    expect(recommendations.textContent).toContain('Cerca de tu zona');
    expect(recommendations.querySelectorAll('a').length).toBe(2);
    expect(mockFitBounds).toHaveBeenLastCalledWith(
      expect.anything(),
      expect.objectContaining({ maxZoom: 11 }),
    );
    location.clear();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.nearby-venues')).toBeNull();
  });

  it('filtra los pines al seleccionar una zona específica', async () => {
    const el = fixture.nativeElement as HTMLElement;
    const northBtn = [...el.querySelectorAll<HTMLButtonElement>('.zone-chip-btn')].find((b) =>
      b.textContent?.includes('Lima Norte'),
    )!;
    mockMarker.mockClear();

    northBtn.click();
    fixture.detectChanges();
    TestBed.flushEffects();
    await fixture.whenStable();

    expect(el.querySelector('.map-count-note')?.textContent).toContain('1 sede en el mapa');
    expect(mockMarker).toHaveBeenCalledTimes(1);
    expect(mockMarker.mock.calls[0][0]).toEqual([-11.9885, -77.0685]);
  });

  it('muestra estado amigable cuando no hay sedes georreferenciadas', () => {
    fixture.componentRef.setInput('venues', [sampleVenues[2]]);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Aún no hay ubicaciones georreferenciadas');
  });
  it('zooms the hovered map with Ctrl + plus without zooming the browser', () => {
    const el = fixture.nativeElement.querySelector('.explorer-map-canvas') as HTMLElement;
    el.dispatchEvent(new MouseEvent('mouseenter'));
    const key = new KeyboardEvent('keydown', {
      key: '+',
      ctrlKey: true,
      cancelable: true,
      bubbles: true,
    });
    document.dispatchEvent(key);
    expect(zoomIn).toHaveBeenCalledTimes(1);
    expect(key.defaultPrevented).toBe(true);
    el.dispatchEvent(new MouseEvent('mouseleave'));
    document.dispatchEvent(
      new KeyboardEvent('keydown', { key: '+', ctrlKey: true, cancelable: true }),
    );
    expect(zoomIn).toHaveBeenCalledTimes(1);
  });

  it('switches to the shared custom pin at street zoom without fitting the bounds again', () => {
    mockFitBounds.mockClear();
    currentZoom = 15;
    zoomEnd();
    const marker = mockMarker.mock.results[0].value;
    expect(marker.setIcon).toHaveBeenCalledWith(
      expect.objectContaining({ className: 'canchero-map-marker' }),
    );
    expect(mockFitBounds).not.toHaveBeenCalled();
    currentZoom = 12;
    zoomEnd();
    expect(marker.setIcon).toHaveBeenLastCalledWith(
      expect.objectContaining({ className: 'canchero-price-pin-wrapper' }),
    );
  });
});
