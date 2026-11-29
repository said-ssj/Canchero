import { ApproximateLocation } from '@core/services/approximate-location.service';
import { ApproximateLocationControl } from '../approximate-location/approximate-location';
import { venueMapPin } from '@shared/utils/venue-map-pin';
import { ensureLeafletStyles } from '@shared/utils/leaflet-css';
import {
  AfterViewInit,
  Component,
  ElementRef,
  InjectionToken,
  HostListener,
  OnDestroy,
  ViewChild,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { Router, RouterLink } from '@angular/router';
import type { Venue } from '@shared/models/venue.model';
import {
  PERU_ZONES,
  type PeruZoneId,
  classifyVenueZone,
  hasValidCoordinates,
} from '@shared/utils/peru-zones';

export interface ZoneFilterChip {
  readonly id: PeruZoneId | 'all';
  readonly label: string;
  readonly count: number;
}

export const LEAFLET_LOADER = new InjectionToken<() => Promise<any>>('LEAFLET_LOADER', {
  providedIn: 'root',
  factory: () => () => import('leaflet'),
});

@Component({
  standalone: true,
  selector: 'app-venues-explorer-map',
  imports: [MatButtonModule, MatIconModule, RouterLink, ApproximateLocationControl],
  templateUrl: './venues-explorer-map.html',
  styleUrl: './venues-explorer-map.css',
})
export class VenuesExplorerMap implements AfterViewInit, OnDestroy {
  protected readonly location = inject(ApproximateLocation);
  protected readonly nearbyVenues = computed(() =>
    this.location
      .rank(this.mappableVenues())
      .filter((v) => this.location.distanceKm(v) <= 100)
      .slice(0, 3),
  );
  private readonly router = inject(Router);
  private readonly loadLeaflet = inject(LEAFLET_LOADER);

  readonly venues = input.required<Venue[]>();
  readonly height = input<string>('440px');
  readonly showZoneFilter = input<boolean>(true);
  readonly initialZone = input<PeruZoneId | 'all'>('all');
  readonly zoneChange = output<PeruZoneId | 'all'>();

  @ViewChild('mapContainer', { static: false })
  private readonly mapContainer?: ElementRef<HTMLElement>;

  protected readonly selectedZone = signal<PeruZoneId | 'all'>('all');
  protected readonly mapLoadError = signal(false);

  protected readonly mappableVenues = computed(() =>
    this.venues().filter((v) => hasValidCoordinates(v)),
  );

  protected readonly zoneOptions = computed<ZoneFilterChip[]>(() => {
    const mappable = this.mappableVenues();
    if (mappable.length === 0) return [];
    const counts = new Map<PeruZoneId, number>();
    for (const v of mappable) {
      const zone = classifyVenueZone(v);
      counts.set(zone, (counts.get(zone) ?? 0) + 1);
    }
    const items: ZoneFilterChip[] = [
      { id: 'all', label: 'Todas las zonas', count: mappable.length },
    ];
    for (const zone of PERU_ZONES) {
      const count = counts.get(zone.id) ?? 0;
      if (count > 0) {
        items.push({ id: zone.id, label: zone.label, count });
      }
    }
    return items;
  });

  protected readonly visibleVenues = computed(() => {
    const zone = this.selectedZone();
    const list = this.mappableVenues();
    if (zone === 'all') return list;
    return list.filter((v) => classifyVenueZone(v) === zone);
  });

  private L: any = null;
  private leafletMap: any = null;
  private markersLayer: any = null;
  private resizeTimer: ReturnType<typeof setTimeout> | null = null;
  private destroyed = false;
  protected mapHovered = false;
  private renderedMarkers: { marker: any; venue: Venue }[] = [];

  constructor() {
    effect(() => {
      const init = this.initialZone();
      untracked(() => {
        if (init && init !== this.selectedZone()) {
          this.selectedZone.set(init);
        }
      });
    });

    effect(() => {
      const items = this.visibleVenues();
      const area = this.location.area();
      const validIds = new Set(this.zoneOptions().map((z) => z.id));
      untracked(() => {
        if (
          this.selectedZone() !== 'all' &&
          validIds.size > 0 &&
          !validIds.has(this.selectedZone())
        ) {
          this.selectedZone.set('all');
          return;
        }
      });
      if (this.leafletMap && this.L) {
        this.renderMarkers(items);
        if (area) {
          const nearby = this.location
            .rank(items)
            .filter((v) => this.location.distanceKm(v) <= 100)
            .slice(0, 3);
          if (nearby.length)
            this.leafletMap.fitBounds(
              this.L.latLngBounds(nearby.map((v) => [v.latitud, v.longitud])),
              { padding: [40, 40], maxZoom: 11 },
            );
          else this.leafletMap.setView([area.latitude, area.longitude], 9);
        }
      }
    });
  }

  protected selectZone(zone: PeruZoneId | 'all'): void {
    this.selectedZone.set(zone);
    this.zoneChange.emit(zone);
  }

  protected formatPinPrice(price: number): string {
    const val = Number(price || 0);
    return Number.isInteger(val) ? `S/ ${val}/h` : `S/ ${val.toFixed(0)}/h`;
  }

  async ngAfterViewInit(): Promise<void> {
    if (typeof window === 'undefined') return;
    const container = this.mapContainer?.nativeElement;
    if (!container) return;

    try {
      const [mod] = await Promise.all([this.loadLeaflet(), ensureLeafletStyles()]);
      if (this.destroyed) return;
      this.L = mod.default || mod;

      this.leafletMap = this.L.map(container, {
        center: [-12.0464, -77.0428],
        zoom: 12,
        zoomControl: true,
        scrollWheelZoom: true,
        keyboard: true,
      });

      this.L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        attribution:
          '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a> contributors',
      }).addTo(this.leafletMap);

      this.markersLayer = this.L.layerGroup().addTo(this.leafletMap);
      this.leafletMap.on('zoomend', () => this.updateMarkerIcons());
      this.renderMarkers(this.visibleVenues());
      const area = this.location.area();
      if (area) this.leafletMap.setView([area.latitude, area.longitude], 10);

      this.leafletMap.invalidateSize();
      this.resizeTimer = setTimeout(() => {
        this.resizeTimer = null;
        if (!this.destroyed) {
          this.leafletMap?.invalidateSize();
        }
      }, 200);
    } catch {
      this.mapLoadError.set(true);
    }
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    if (this.resizeTimer) {
      clearTimeout(this.resizeTimer);
      this.resizeTimer = null;
    }
    if (this.leafletMap) {
      this.leafletMap.remove();
      this.leafletMap = null;
      this.markersLayer = null;
    }
  }

  private renderMarkers(venues: Venue[]): void {
    if (!this.leafletMap || !this.markersLayer || !this.L) return;
    this.markersLayer.clearLayers();
    this.renderedMarkers = [];

    if (venues.length === 0) {
      this.leafletMap.setView([-12.0464, -77.0428], 12);
      return;
    }

    const boundsCoords: [number, number][] = [];
    for (const venue of venues) {
      const lat = Number(venue.latitud);
      const lng = Number(venue.longitud);
      if (!Number.isFinite(lat) || !Number.isFinite(lng)) continue;

      boundsCoords.push([lat, lng]);
      const icon = this.iconFor(venue);

      const marker = this.L.marker([lat, lng], {
        icon,
        title: venue.nombre,
      });
      marker.bindPopup(() => this.buildPopupNode(venue), {
        maxWidth: 260,
        className: 'canchero-map-popup-shell',
      });
      marker.addTo(this.markersLayer);
      this.renderedMarkers.push({ marker, venue });
    }

    if (boundsCoords.length === 1) {
      this.leafletMap.setView(boundsCoords[0], 15);
    } else if (boundsCoords.length > 1) {
      const bounds = this.L.latLngBounds(boundsCoords);
      this.leafletMap.fitBounds(bounds, { padding: [40, 40], maxZoom: 15 });
    }
  }

  @HostListener('document:keydown', ['$event'])
  protected zoomFromKeyboard(event: KeyboardEvent): void {
    const container = this.mapContainer?.nativeElement;
    if (
      !this.leafletMap ||
      !container ||
      (!this.mapHovered && !container.contains(document.activeElement))
    )
      return;
    const target = event.target as HTMLElement | null;
    if (target?.closest?.('input,textarea,[contenteditable="true"]') || event.altKey) return;
    const zoomIn = ['+', '=', 'Add'].includes(event.key);
    const zoomOut = ['-', '_', 'Subtract'].includes(event.key);
    if (!zoomIn && !zoomOut) return;
    event.preventDefault();
    event.stopPropagation();
    if (zoomIn) this.leafletMap.zoomIn();
    else this.leafletMap.zoomOut();
  }

  private iconFor(venue: Venue): any {
    if ((this.leafletMap?.getZoom() ?? 12) >= 15) return venueMapPin(this.L);
    const pinEl = document.createElement('div');
    pinEl.className = 'canchero-price-pin';
    pinEl.textContent = this.formatPinPrice(venue.precioBase);
    return this.L.divIcon({
      className: 'canchero-price-pin-wrapper',
      html: pinEl.outerHTML,
      iconSize: [78, 30],
      iconAnchor: [39, 15],
    });
  }

  private updateMarkerIcons(): void {
    if (this.destroyed) return;
    for (const { marker, venue } of this.renderedMarkers) marker.setIcon(this.iconFor(venue));
  }

  private buildPopupNode(venue: Venue): HTMLElement {
    const root = document.createElement('div');
    root.className = 'canchero-popup-card';

    if (venue.verificada) {
      const badge = document.createElement('span');
      badge.className = 'canchero-popup-badge';
      badge.textContent = 'Sede verificada';
      root.appendChild(badge);
    }

    const title = document.createElement('h4');
    title.className = 'canchero-popup-title';
    title.textContent = venue.nombre;
    root.appendChild(title);

    const loc = document.createElement('p');
    loc.className = 'canchero-popup-loc';
    loc.textContent = venue.ciudad ? `${venue.distrito}, ${venue.ciudad}` : venue.distrito;
    root.appendChild(loc);

    const sports = this.extractSports(venue);
    if (sports.length > 0) {
      const sportsEl = document.createElement('p');
      sportsEl.className = 'canchero-popup-sports';
      sportsEl.textContent = sports.slice(0, 3).join(' · ');
      root.appendChild(sportsEl);
    }

    const footer = document.createElement('div');
    footer.className = 'canchero-popup-footer';

    const price = document.createElement('strong');
    price.className = 'canchero-popup-price';
    price.textContent = `Desde S/ ${Number(venue.precioBase || 0).toFixed(0)}/h`;
    footer.appendChild(price);

    const cta = document.createElement('button');
    cta.type = 'button';
    cta.className = 'canchero-popup-cta';
    cta.textContent = 'Ver sede';
    cta.addEventListener('click', () => {
      void this.router.navigate(['/sedes', venue.id]);
    });
    footer.appendChild(cta);

    root.appendChild(footer);
    return root;
  }

  private extractSports(venue: Venue): string[] {
    const set: string[] = [];
    for (const c of venue.canchas ?? []) {
      if (!c.disponible) continue;
      const label = (c.formato || c.tipo || '').trim();
      if (label && !set.includes(label)) {
        set.push(label);
      }
    }
    return set;
  }
}
