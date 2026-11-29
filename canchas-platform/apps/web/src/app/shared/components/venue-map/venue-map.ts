import { venueMapPin } from '@shared/utils/venue-map-pin';
import { ensureLeafletStyles } from '@shared/utils/leaflet-css';
import {
  AfterViewInit,
  Component,
  ElementRef,
  OnDestroy,
  ViewChild,
  effect,
  input,
} from '@angular/core';

@Component({
  standalone: true,
  selector: 'app-venue-map',
  template: `
    <div
      #mapEl
      class="canchero-venue-map"
      [style.height]="height()"
      aria-label="Ubicación de la sede en el mapa"
    ></div>
  `,
  styles: `
    :host {
      display: block;
      width: 100%;
    }
    .canchero-venue-map {
      width: 100%;
      min-height: 220px;
      display: block;
      z-index: 1;
    }
  `,
})
export class VenueMap implements AfterViewInit, OnDestroy {
  readonly lat = input.required<number>();
  readonly lng = input.required<number>();
  readonly zoom = input<number>(16);
  readonly height = input<string>('260px');

  @ViewChild('mapEl', { static: true })
  private readonly mapEl!: ElementRef<HTMLElement>;

  private leafletMap: any = null;
  private leafletMarker: any = null;
  private resizeTimer: ReturnType<typeof setTimeout> | null = null;
  private destroyed = false;

  constructor() {
    effect(() => {
      const lat = this.lat();
      const lng = this.lng();
      const zoom = this.zoom();
      if (this.leafletMap && this.leafletMarker && Number.isFinite(lat) && Number.isFinite(lng)) {
        this.leafletMarker.setLatLng([lat, lng]);
        this.leafletMap.setView([lat, lng], zoom);
      }
    });
  }

  async ngAfterViewInit(): Promise<void> {
    if (typeof window === 'undefined') return;
    try {
      const [mod] = await Promise.all([import('leaflet'), ensureLeafletStyles()]);
      const L = mod.default || mod;
      if (this.destroyed) return;
      const container = this.mapEl?.nativeElement;
      if (!container) return;

      const initialLat = Number.isFinite(this.lat()) ? this.lat() : -12.1192;
      const initialLng = Number.isFinite(this.lng()) ? this.lng() : -77.029;

      this.leafletMap = L.map(container, {
        center: [initialLat, initialLng],
        zoom: this.zoom(),
        zoomControl: true,
      });

      L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
        maxZoom: 19,
        attribution:
          '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener">OpenStreetMap</a> contributors',
      }).addTo(this.leafletMap);

      const pinIcon = venueMapPin(L);

      this.leafletMarker = L.marker([initialLat, initialLng], {
        draggable: false,
        icon: pinIcon,
      }).addTo(this.leafletMap);

      this.leafletMap.invalidateSize();
      this.resizeTimer = setTimeout(() => {
        this.resizeTimer = null;
        if (!this.destroyed) {
          this.leafletMap?.invalidateSize();
        }
      }, 250);
    } catch (err) {
      console.warn('Leaflet map init error:', err);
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
      this.leafletMarker = null;
    }
  }
}
