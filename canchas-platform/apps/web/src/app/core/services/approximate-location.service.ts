import { Injectable, signal } from '@angular/core';
import type { Venue } from '@shared/models/venue.model';

export interface ApproximateArea {
  latitude: number;
  longitude: number;
  radiusKm: number;
}

/** Consentimiento explícito; solo memoria. No envía coordenadas a la API ni a un geocodificador. */
@Injectable({ providedIn: 'root' })
export class ApproximateLocation {
  readonly area = signal<ApproximateArea | null>(null);
  readonly pending = signal(false);
  readonly message = signal('');
  private generation = 0;

  request(): void {
    if (this.pending()) return;
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      this.message.set(
        'Tu navegador no ofrece ubicación. Puedes elegir tu ciudad o zona manualmente.',
      );
      return;
    }
    this.pending.set(true);
    this.message.set('');
    const generation = ++this.generation;
    navigator.geolocation.getCurrentPosition(
      (position) => {
        if (generation !== this.generation) return;
        const { latitude, longitude, accuracy } = position.coords;
        if (
          !Number.isFinite(latitude) ||
          !Number.isFinite(longitude) ||
          Math.abs(latitude) > 90 ||
          Math.abs(longitude) > 180
        ) {
          this.pending.set(false);
          this.message.set('No pudimos determinar tu zona. Elige una ciudad manualmente.');
          return;
        }
        // Cuadrícula de ~11 km: se descarta inmediatamente la precisión del dispositivo.
        this.area.set({
          latitude: Math.round(latitude * 10) / 10,
          longitude: Math.round(longitude * 10) / 10,
          radiusKm: Math.max(15, Number.isFinite(accuracy) ? accuracy / 1000 : 15),
        });
        this.pending.set(false);
        this.message.set(
          'Usamos una zona aproximada, solo durante esta visita. Puedes quitarla cuando quieras.',
        );
      },
      (error) => {
        if (generation !== this.generation) return;
        this.pending.set(false);
        this.message.set(
          error.code === 1
            ? 'No se concedió el permiso. Puedes seguir buscando por ciudad o distrito.'
            : 'No pudimos obtener tu zona. Intenta otra vez o elige tu ciudad.',
        );
      },
      { enableHighAccuracy: false, timeout: 10000, maximumAge: 300000 },
    );
  }

  clear(): void {
    ++this.generation;
    this.area.set(null);
    this.pending.set(false);
    this.message.set('');
  }

  distanceKm(venue: Venue): number {
    const area = this.area();
    const lat = venue.latitud,
      lng = venue.longitud;
    if (
      !area ||
      lat == null ||
      lng == null ||
      !Number.isFinite(lat) ||
      !Number.isFinite(lng) ||
      (lat === 0 && lng === 0) ||
      Math.abs(lat) > 90 ||
      Math.abs(lng) > 180
    )
      return Infinity;
    const rad = (v: number) => (v * Math.PI) / 180;
    const a =
      Math.sin(rad(lat - area.latitude) / 2) ** 2 +
      Math.cos(rad(area.latitude)) *
        Math.cos(rad(lat)) *
        Math.sin(rad(lng - area.longitude) / 2) ** 2;
    return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
  }

  rank(venues: Venue[]): Venue[] {
    if (!this.area()) return venues;
    return [...venues].sort((a, b) => this.distanceKm(a) - this.distanceKm(b));
  }
}
