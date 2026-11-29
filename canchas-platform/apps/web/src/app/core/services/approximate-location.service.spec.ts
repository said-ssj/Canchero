import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ApproximateLocation } from './approximate-location.service';
import type { Venue } from '@shared/models/venue.model';

afterEach(() => vi.unstubAllGlobals());
describe('Ubicación aproximada y consentimiento', () => {
  function setup() {
    const getCurrentPosition = vi.fn();
    vi.stubGlobal('navigator', { geolocation: { getCurrentPosition } });
    return { service: TestBed.inject(ApproximateLocation), getCurrentPosition };
  }
  it('no solicita ubicación al construir y descarta la precisión antes de recomendar', () => {
    const { service, getCurrentPosition } = setup();
    expect(getCurrentPosition).not.toHaveBeenCalled();
    service.request();
    expect(getCurrentPosition.mock.calls[0][2]).toMatchObject({
      enableHighAccuracy: false,
      timeout: 10000,
    });
    getCurrentPosition.mock.calls[0][0]({
      coords: { latitude: -12.046432, longitude: -77.042891, accuracy: 8 },
    });
    expect(service.area()).toEqual({ latitude: -12, longitude: -77, radiusKm: 15 });
    expect(service.pending()).toBe(false);
  });
  it('permite seguir sin ubicación cuando se rechaza el permiso', () => {
    const { service, getCurrentPosition } = setup();
    service.request();
    getCurrentPosition.mock.calls[0][1]({ code: 1 });
    expect(service.area()).toBeNull();
    expect(service.message()).toContain('No se concedió');
    expect(service.pending()).toBe(false);
  });
  it('quitar la ubicación invalida una respuesta tardía y permite volver a pedirla', () => {
    const { service, getCurrentPosition } = setup();
    service.request();
    service.request();
    expect(getCurrentPosition).toHaveBeenCalledTimes(1);
    service.clear();
    getCurrentPosition.mock.calls[0][0]({ coords: { latitude: -12, longitude: -77, accuracy: 4 } });
    expect(service.area()).toBeNull();
    service.request();
    expect(getCurrentPosition).toHaveBeenCalledTimes(2);
  });
  it('ordena por cercanía sin mutar el catálogo y deja al final las sedes sin coordenadas', () => {
    const { service } = setup();
    service.area.set({ latitude: -12, longitude: -77, radiusKm: 15 });
    const venue = (id: string, latitud?: number, longitud?: number) =>
      ({ id, latitud, longitud }) as Venue;
    const original = [
      venue('lejana', -16, -72),
      venue('sin-mapa'),
      venue('cercana', -12.01, -77.01),
    ];
    expect(service.rank(original).map((v) => v.id)).toEqual(['cercana', 'lejana', 'sin-mapa']);
    expect(original[0].id).toBe('lejana');
    service.clear();
    expect(service.rank(original)).toBe(original);
  });
});
