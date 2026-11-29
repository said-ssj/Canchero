import { ApproximateLocationControl } from '@shared/components/approximate-location/approximate-location';
import { ApproximateLocation } from '@core/services/approximate-location.service';
import { VenuePreferences } from '@core/services/venue-preferences.service';
import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTooltipModule } from '@angular/material/tooltip';
import { ActivatedRoute, Router, RouterLink, convertToParamMap } from '@angular/router';
import { SeoService } from '@core/services/seo.service';
import { DatabaseService } from '@core/supabase/database.service';
import { CourtFilterService, type CourtFacet } from '@core/services/court-filter.service';
import { MapsService } from '@core/services/maps.service';
import { ToastService } from '@core/services/toast.service';
import { VenueAlertsService } from '@core/services/venue-alerts.service';
import { normalizeText } from '@core/models/search.model';
import { getLimaDate } from '@core/utils/availability.utils';
import { VenueAlertBell } from '@shared/components/venue-alert-bell/venue-alert-bell';
import { VenueAlertDialog } from '@shared/components/venue-alert-dialog/venue-alert-dialog';
import { VenuesExplorerMap } from '@shared/components/venues-explorer-map/venues-explorer-map';
import type { Venue } from '@shared/models/venue.model';
import { PERU_ZONES, classifyVenueZone, type PeruZoneId } from '@shared/utils/peru-zones';
import {
  resolveDistrictFromSlug,
  resolveSportFromSlug,
  slugifySegment,
} from '@shared/utils/seo-slugs';

@Component({
  imports: [
    RouterLink,
    MatButtonModule,
    MatDatepickerModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatSelectModule,
    MatTooltipModule,
    VenueAlertBell,
    VenuesExplorerMap,
    ApproximateLocationControl,
  ],
  providers: [provideNativeDateAdapter()],
  selector: 'app-sedes',
  styleUrl: './sedes.css',
  templateUrl: './sedes.html',
})
export class Sedes {
  protected readonly location = inject(ApproximateLocation);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly db = inject(DatabaseService);
  protected readonly courtFilters = inject(CourtFilterService);
  private readonly mapsService = inject(MapsService);
  private readonly toast = inject(ToastService);
  protected readonly preferences = inject(VenuePreferences);
  protected readonly venueAlerts = inject(VenueAlertsService);
  private readonly dialog = inject(MatDialog);
  private readonly seo = inject(SeoService, { optional: true });

  private readonly queryParams = toSignal(this.route.queryParamMap);
  private readonly routeParams = this.route.paramMap
    ? toSignal(this.route.paramMap, {
        initialValue: this.route.snapshot?.paramMap ?? convertToParamMap({}),
      })
    : signal(this.route.snapshot?.paramMap ?? convertToParamMap({}));

  protected readonly friendlySeoHeading = computed(() => {
    const pp = this.routeParams();
    const sportSlug = (pp?.get('deporte') || '').trim();
    const districtSlug = (pp?.get('distrito') || '').trim();
    if (!sportSlug && !districtSlug) {
      return {
        title: 'Sedes deportivas',
        subtitle: 'Encuentra una cancha para tu próximo partido.',
      };
    }
    const sport = resolveSportFromSlug(sportSlug);
    const districtName = resolveDistrictFromSlug(
      districtSlug,
      this.venues()
        .map((v) => v.distrito)
        .filter(Boolean),
    );
    const title = [
      sport ? `Canchas de ${sport.label}` : 'Canchas deportivas',
      districtName ? `en ${districtName}` : '',
    ]
      .filter(Boolean)
      .join(' ');
    const subtitle = districtName
      ? `Complejos deportivos verificados en ${districtName} con horarios reales y reserva en línea.`
      : 'Complejos deportivos verificados con horarios reales y reserva en línea.';
    return { title, subtitle };
  });

  protected readonly zonaLabel = computed(() => {
    const z = this.zona();
    if (z === 'all') return '';
    return PERU_ZONES.find((item) => item.id === z)?.label ?? z;
  });

  constructor() {
    effect(() => {
      const pp = this.routeParams();
      const allVenues = this.venues();
      untracked(() => {
        if (!pp) return;
        const sportSlug = (pp.get('deporte') || '').trim();
        const districtSlug = (pp.get('distrito') || '').trim();
        if (!sportSlug && !districtSlug) return;

        const sport = resolveSportFromSlug(sportSlug);
        if (sport) {
          if (sport.formato) {
            this.courtFilters.setFormato(sport.formato);
            this.deporte.set('all');
          } else {
            this.deporte.set(sport.label);
          }
        }

        const districts = allVenues.map((v) => v.distrito).filter(Boolean);
        if (districtSlug) {
          if (slugifySegment(districtSlug) === 'lima') {
            this.ciudad.set('Lima');
            this.distrito.set('all');
          } else {
            const matchedDistrict = resolveDistrictFromSlug(districtSlug, districts);
            if (matchedDistrict) {
              this.distrito.set(matchedDistrict);
            }
          }
        }

        const heading = this.friendlySeoHeading();
        const canonicalSegments = [sportSlug, districtSlug].filter(Boolean).join('/');
        this.seo?.update({
          title: `${heading.title} | Canchero`,
          description: heading.subtitle,
          canonicalPath: canonicalSegments ? `/canchas/${canonicalSegments}` : '/sedes',
        });
      });
    });

    effect(() => {
      const qp = this.queryParams();
      // La URL hidrata los filtros; escribir en el buscador no debe volver a aplicar una URL anterior.
      untracked(() => {
        if (!qp) return;

        const qVal = (qp.get('q') || qp.get('buscar') || '').trim();
        if (qVal !== this.busqueda()) {
          this.busqueda.set(qVal);
        }

        const ciudadVal = qp.get('ciudad');
        if (ciudadVal && ciudadVal !== this.ciudad()) {
          this.ciudad.set(ciudadVal);
        }

        const distritoVal = qp.get('distrito');
        if (distritoVal && distritoVal !== this.distrito()) {
          this.distrito.set(distritoVal);
        }

        const zonaVal = (qp.get('zona') || '').trim() as PeruZoneId;
        if (
          zonaVal === 'lima-centro' ||
          zonaVal === 'lima-norte' ||
          zonaVal === 'lima-sur' ||
          zonaVal === 'lima-este' ||
          zonaVal === 'callao' ||
          zonaVal === 'otras-ciudades'
        ) {
          this.zona.set(zonaVal);
        } else if (!qp.get('zona') && this.zona() !== 'all') {
          this.zona.set('all');
        }

        const vistaVal = (qp.get('vista') || '').trim().toLowerCase();
        if (vistaVal === 'mapa') {
          this.layoutMode.set('map');
        }

        const formatoVal = qp.get('formato');
        if (formatoVal) {
          const mapped = this.mapSportToFormato(formatoVal) ?? formatoVal.toLowerCase();
          this.courtFilters.setFormato(mapped);
        }

        const deporteVal = qp.get('deporte');
        if (deporteVal) {
          const mappedFormato = this.mapSportToFormato(deporteVal);
          if (mappedFormato && !formatoVal) {
            this.courtFilters.setFormato(mappedFormato);
            this.deporte.set('all');
          } else if (!mappedFormato) {
            this.deporte.set(deporteVal.trim());
          }
        }

        const fechaRaw = (qp.get('fecha') || '').trim();
        const horaRaw = (qp.get('hora') || '').trim();
        const nextFecha = /^\d{4}-\d{2}-\d{2}$/.test(fechaRaw) ? fechaRaw : '';
        const nextHora = /^\d{1,2}(:\d{2})?$/.test(horaRaw)
          ? `${horaRaw.split(':')[0].padStart(2, '0')}:00`
          : '';
        if (nextFecha !== this.fecha() || nextHora !== this.hora()) {
          this.fecha.set(nextFecha || (nextHora ? getLimaDate() : ''));
          this.hora.set(nextHora);
          if (this.fecha() || this.hora()) {
            void this.refreshServerAvailability();
          }
        }

        const superficieVal = qp.get('superficie');
        if (superficieVal) {
          let mapped = superficieVal.toLowerCase();
          if (mapped.includes('sintetico') || mapped.includes('gras')) mapped = 'sintetico';
          else if (mapped.includes('natural')) mapped = 'natural';
          else if (mapped.includes('losa') || mapped.includes('cemento')) mapped = 'losa';
          this.courtFilters.setSuperficie(mapped);
        }

        const coberturaVal = qp.get('cobertura');
        if (coberturaVal) {
          this.courtFilters.setCobertura(coberturaVal.toLowerCase());
        }

        const equipamientoVal = qp.get('equipamiento');
        if (equipamientoVal) {
          this.courtFilters.setEquipamiento(equipamientoVal.toLowerCase());
        }
      });
    });
  }

  protected readonly isLoading = computed(() => this.db.catalogLoading());
  protected readonly catalogError = computed(() => this.db.catalogError());
  protected readonly showSkeleton = computed(() => this.isLoading() && !this.venues().length);
  protected readonly fallbackVenueImg = '/images/venue-placeholder.svg';
  protected readonly layoutMode = signal<'grid' | 'list' | 'map'>('list');
  protected readonly zona = signal<PeruZoneId | 'all'>('all');
  protected readonly sortBy = signal<'recomendados' | 'precio_asc' | 'rating_desc'>('recomendados');
  private readonly brokenPhotoIds = signal<Set<string>>(new Set());

  protected readonly venues = computed(() => this.db.getVenuesPublicos());

  protected readonly cities = computed(() =>
    [
      ...new Set(
        this.venues()
          .map((v) => v.ciudad)
          .filter(Boolean),
      ),
    ].sort(),
  );

  protected onImgError(event: Event, venueId?: string): void {
    const img = event.target as HTMLImageElement;
    if (img && img.getAttribute('src') !== this.fallbackVenueImg) {
      img.src = this.fallbackVenueImg;
    }
    if (venueId) {
      this.brokenPhotoIds.update((set) => {
        const next = new Set(set);
        next.add(venueId);
        return next;
      });
    }
  }

  protected hasCustomPhoto(venue: Venue): boolean {
    const first = venue.fotos?.[0]?.trim();
    if (!first || first === this.fallbackVenueImg || first.includes('venue-placeholder')) {
      return false;
    }
    return !this.brokenPhotoIds().has(venue.id);
  }

  protected primaryFormat(venue: Venue): string {
    const formats = [
      ...new Set(venue.canchas.map((c) => (c.formato || c.tipo || '').trim()).filter(Boolean)),
    ];
    if (formats.length === 0) return 'Fútbol 7';
    if (formats.length === 1) return formats[0];
    const secondNum = formats[1].replace(/^Fútbol\s*/i, '').trim();
    return secondNum ? `${formats[0]} / ${secondNum}` : formats[0];
  }

  protected primarySurface(venue: Venue): string {
    const raw = (venue.canchas[0]?.superficie || '').toLowerCase();
    if (raw.includes('losa') || raw.includes('cemento')) return 'Losa';
    if (raw.includes('parquet') || raw.includes('madera')) return 'Parquet';
    return 'Gras';
  }

  protected getVenueBadges(venue: Venue): string[] {
    const badges: string[] = [];
    const firstCourt = venue.canchas[0];
    if (firstCourt) {
      if (firstCourt.formato || firstCourt.tipo) {
        badges.push(firstCourt.formato || firstCourt.tipo);
      }
      if (firstCourt.superficie) {
        badges.push(firstCourt.superficie);
      }
      if (firstCourt.cobertura) {
        badges.push(firstCourt.cobertura);
      }
    }
    if (Array.isArray(venue.amenidades)) {
      for (const a of venue.amenidades) {
        if (!badges.includes(a)) {
          badges.push(a);
        }
      }
    }
    return badges;
  }

  protected onSortChange(event: Event): void {
    const value = (event.target as HTMLSelectElement).value;
    if (value === 'precio_asc' || value === 'rating_desc' || value === 'recomendados') {
      this.sortBy.set(value);
    }
  }

  protected readonly ciudad = signal('all');
  protected readonly distrito = signal('all');
  protected readonly busqueda = signal('');
  protected readonly deporte = signal('all');
  protected readonly fecha = signal('');
  protected readonly hora = signal('');
  protected readonly view = signal<'all' | 'fav'>('all');
  protected readonly availableVenueIds = signal<Set<string> | null>(null);
  protected readonly availabilityChecking = signal(false);
  protected readonly availabilityError = signal('');
  private availabilityReqId = 0;

  protected readonly minDate = new Date(new Date().setHours(0, 0, 0, 0));
  protected readonly selectedDateObj = computed<Date | null>(() => {
    const val = this.fecha();
    if (!/^\d{4}-\d{2}-\d{2}$/.test(val)) return null;
    const [y, m, d] = val.split('-').map(Number);
    return new Date(y, m - 1, d);
  });

  protected readonly hourOptions = Array.from({ length: 16 }, (_, idx) => {
    const h = idx + 8;
    const hh = String(h).padStart(2, '0');
    const end = h + 1 === 24 ? '00' : String(h + 1).padStart(2, '0');
    return { value: `${hh}:00`, label: `${hh}:00 - ${end}:00` };
  });

  protected readonly favorites = this.preferences.favorites;

  protected readonly distritoOptions = computed<{
    topLabel: string;
    groups: { label: string; districts: string[] }[];
  }>(() => {
    const ciudad = this.ciudad();
    if (ciudad === 'all') {
      return {
        topLabel: 'Todos los distritos',
        groups: this.cities().map((city) => ({
          label: this.capitalize(city),
          districts: this.getDistritosPorCiudad(city),
        })),
      };
    }
    return {
      topLabel: `Todos los distritos de ${this.capitalize(ciudad)}`,
      groups: [{ label: this.capitalize(ciudad), districts: this.getDistritosPorCiudad(ciudad) }],
    };
  });

  private readonly scopedVenues = computed<Venue[]>(() => {
    let venues = this.venues().filter((venue) => {
      if (this.ciudad() !== 'all' && venue.ciudad.toLowerCase() !== this.ciudad().toLowerCase())
        return false;
      if (
        this.distrito() !== 'all' &&
        venue.distrito.toLowerCase() !== this.distrito().toLowerCase()
      )
        return false;
      if (this.zona() !== 'all' && classifyVenueZone(venue) !== this.zona()) return false;
      return true;
    });
    if (this.view() === 'fav') {
      venues = venues.filter((venue) => this.favorites().has(venue.id));
    }
    if (this.deporte() !== 'all') {
      const sportNeedle = normalizeText(this.deporte());
      venues = venues.filter((venue) =>
        venue.canchas.some((c) =>
          normalizeText(`${c.formato || ''} ${c.tipo || ''}`).includes(sportNeedle),
        ),
      );
    }
    if ((this.fecha() || this.hora()) && this.availableVenueIds() !== null) {
      const allowedIds = this.availableVenueIds()!;
      venues = venues.filter((venue) => allowedIds.has(venue.id));
    }
    const query = normalizeText(this.busqueda());
    if (query) {
      venues = venues.filter((venue) => {
        const courtNames = venue.canchas
          .map((c) => `${c.nombre} ${c.formato || c.tipo || ''} ${c.superficie || ''}`)
          .join(' ');
        const fullText = normalizeText(
          `${venue.nombre} ${venue.distrito} ${venue.ciudad} ${venue.direccion || ''} ${courtNames} ${(venue.amenidades || []).join(' ')}`,
        );
        return fullText.includes(query);
      });
    }
    return venues;
  });

  private readonly scopedCourts = computed(() =>
    this.scopedVenues().flatMap((venue) => venue.canchas),
  );
  protected readonly filteredVenues = computed(() => {
    const list = this.scopedVenues().filter(
      (venue) =>
        !this.courtFilters.hasActiveCourtFilters() || this.courtFilters.matchesVenue(venue),
    );
    const sort = this.sortBy();
    if (sort === 'precio_asc') {
      return [...list].sort((a, b) => (a.precioBase || 0) - (b.precioBase || 0));
    }
    if (sort === 'rating_desc') {
      return [...list].sort((a, b) => (b.rating || 0) - (a.rating || 0));
    }
    return this.location.rank(list);
  });
  protected readonly courtOptions = computed(() => ({
    formato: this.courtFilters.optionsFor('formato', this.scopedCourts()),
    superficie: this.courtFilters.optionsFor('superficie', this.scopedCourts()),
    cobertura: this.courtFilters.optionsFor('cobertura', this.scopedCourts()),
    equipamiento: this.courtFilters.optionsFor('equipamiento', this.scopedCourts()),
  }));

  protected changeCourtFilter(facet: CourtFacet, value: string): void {
    this.courtFilters[facet].set(value);
    this.updateUrlParams();
  }

  protected retryCatalog(): void {
    void this.db.refreshCatalogo();
  }

  protected readonly countFav = computed(() => this.favorites().size);

  protected readonly isFiltered = computed(
    () =>
      this.ciudad() !== 'all' ||
      this.distrito() !== 'all' ||
      this.zona() !== 'all' ||
      this.deporte() !== 'all' ||
      this.fecha() !== '' ||
      this.hora() !== '' ||
      this.busqueda().trim() !== '' ||
      this.courtFilters.hasActiveCourtFilters() ||
      this.view() === 'fav',
  );

  protected readonly pills = computed(() => ({
    all: this.view() === 'all',
    fav: this.view() === 'fav',
  }));

  private getDistritosPorCiudad(ciudad: string): string[] {
    return [
      ...new Set(
        this.venues()
          .filter((v) => v.ciudad.toLowerCase() === ciudad.toLowerCase())
          .map((v) => v.distrito)
          .filter(Boolean),
      ),
    ].sort();
  }

  protected capitalize(value: string): string {
    return value
      .split(' ')
      .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
      .join(' ');
  }

  protected disponibleCount(venue: Venue): number {
    return venue.canchas.filter((cancha) => cancha.disponible).length;
  }

  protected onCityChange(value: string): void {
    this.ciudad.set(value);
    this.distrito.set('all');
    if (!this.isLoading() || this.venues().length)
      this.courtFilters.clearUnavailable(this.scopedCourts());
    this.updateUrlParams();
  }

  protected onDistritoChange(value: string): void {
    this.distrito.set(value);
    if (!this.isLoading() || this.venues().length)
      this.courtFilters.clearUnavailable(this.scopedCourts());
    this.updateUrlParams();
  }

  protected onSearch(event: Event): void {
    this.busqueda.set((event.target as HTMLInputElement).value);
    this.updateUrlParams();
  }

  protected clearSearchTerm(): void {
    this.busqueda.set('');
    this.updateUrlParams();
  }

  protected selectView(view: 'all' | 'fav'): void {
    this.view.set(view);
  }

  protected resetFilters(): void {
    this.view.set('all');
    this.ciudad.set('all');
    this.distrito.set('all');
    this.zona.set('all');
    this.deporte.set('all');
    this.fecha.set('');
    this.hora.set('');
    this.availableVenueIds.set(null);
    this.availabilityError.set('');
    this.busqueda.set('');
    this.courtFilters.resetCourtFilters();
    this.updateUrlParams();
  }

  protected onMapZoneChange(zone: PeruZoneId | 'all'): void {
    if (this.zona() === zone) return;
    this.zona.set(zone);
    this.updateUrlParams();
  }

  protected onDatePicked(date: Date | null): void {
    if (!date) {
      this.clearDateTimeFilter();
      return;
    }
    const y = date.getFullYear();
    const m = String(date.getMonth() + 1).padStart(2, '0');
    const d = String(date.getDate()).padStart(2, '0');
    this.fecha.set(`${y}-${m}-${d}`);
    void this.refreshServerAvailability();
    this.updateUrlParams();
  }

  protected onHoraChange(value: string): void {
    this.hora.set(value);
    if (value && !this.fecha()) {
      this.fecha.set(getLimaDate());
    }
    if (!this.fecha() && !value) {
      this.availableVenueIds.set(null);
      this.availabilityError.set('');
    } else {
      void this.refreshServerAvailability();
    }
    this.updateUrlParams();
  }

  protected clearZonaFilter(): void {
    this.zona.set('all');
    this.updateUrlParams();
  }

  protected clearDateTimeFilter(): void {
    this.fecha.set('');
    this.hora.set('');
    this.availableVenueIds.set(null);
    this.availabilityError.set('');
    this.updateUrlParams();
  }

  private async refreshServerAvailability(): Promise<void> {
    if (!this.fecha() && !this.hora()) {
      this.availableVenueIds.set(null);
      this.availabilityChecking.set(false);
      this.availabilityError.set('');
      return;
    }
    if (typeof this.db.fetchAvailableVenueIds !== 'function') return;
    const reqId = ++this.availabilityReqId;
    this.availabilityChecking.set(true);
    this.availabilityError.set('');
    try {
      const ids = await this.db.fetchAvailableVenueIds(
        this.fecha() || getLimaDate(),
        this.hora() || undefined,
      );
      if (reqId === this.availabilityReqId) {
        this.availableVenueIds.set(ids);
      }
    } catch {
      if (reqId === this.availabilityReqId) {
        this.availableVenueIds.set(null);
        this.availabilityError.set('No se pudo validar disponibilidad horaria en el servidor.');
      }
    } finally {
      if (reqId === this.availabilityReqId) {
        this.availabilityChecking.set(false);
      }
    }
  }

  private mapSportToFormato(raw: string): string | null {
    const clean = normalizeText(raw).replaceAll('-', ' ');
    if (clean === 'f5' || clean === 'futbol 5') return 'f5';
    if (clean === 'f6' || clean === 'futbol 6') return 'f6';
    if (clean === 'f7' || clean === 'futbol 7') return 'f7';
    if (clean === 'f8' || clean === 'futbol 8') return 'f8';
    if (clean === 'f9' || clean === 'futbol 9') return 'f9';
    if (clean === 'f11' || clean === 'futbol 11') return 'f11';
    if (clean === 'playa' || clean === 'futbol playa') return 'playa';
    return null;
  }

  private updateUrlParams(): void {
    const params: Record<string, string | null> = {};
    const q = this.busqueda().trim();
    params['q'] = q ? q : null;
    params['buscar'] = null;
    params['ciudad'] = this.ciudad() !== 'all' ? this.ciudad() : null;
    params['distrito'] = this.distrito() !== 'all' ? this.distrito() : null;
    params['zona'] = this.zona() !== 'all' ? this.zona() : null;
    params['deporte'] = this.deporte() !== 'all' ? this.deporte() : null;
    params['fecha'] = this.fecha() ? this.fecha() : null;
    params['hora'] = this.hora() ? this.hora() : null;
    params['formato'] = this.courtFilters.formato() !== 'all' ? this.courtFilters.formato() : null;
    params['superficie'] =
      this.courtFilters.superficie() !== 'all' ? this.courtFilters.superficie() : null;
    params['cobertura'] =
      this.courtFilters.cobertura() !== 'all' ? this.courtFilters.cobertura() : null;
    params['equipamiento'] =
      this.courtFilters.equipamiento() !== 'all' ? this.courtFilters.equipamiento() : null;

    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: params,
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }

  protected goDetail(id: string): void {
    void this.router.navigate(['/sedes', id]);
  }

  protected getDirectionsUrl(venue: Venue): string {
    const lat = venue.latitud != null ? Number(venue.latitud) : -14.06778;
    const lng = venue.longitud != null ? Number(venue.longitud) : -75.72861;
    return this.mapsService.getGoogleMapsDirectionsUrl(lat, lng);
  }

  protected hasVenueCoordinates(venue: Venue): boolean {
    return (
      venue.latitud != null &&
      venue.longitud != null &&
      Number.isFinite(Number(venue.latitud)) &&
      Number.isFinite(Number(venue.longitud)) &&
      Math.abs(Number(venue.latitud)) <= 90 &&
      Math.abs(Number(venue.longitud)) <= 180
    );
  }

  protected stop(event: Event): void {
    event.stopPropagation();
  }

  protected async toggleFav(event: Event, id: string): Promise<void> {
    event.stopPropagation();
    if (await this.preferences.toggleFavorite(id))
      this.showToast(
        this.favorites().has(id) ? 'Sede guardada en tus favoritos' : 'Sede eliminada de favoritos',
        false,
      );
  }

  protected getVenueSports(venue: Venue): string[] {
    const list: string[] = [];
    for (const c of venue.canchas) {
      if (!c.disponible) continue;
      const label = (c.formato || c.tipo || '').trim();
      if (label && !list.includes(label)) list.push(label);
    }
    return list;
  }

  protected openAvailabilityWatchFromFilters(): void {
    if (
      !this.venueAlerts.requireLoginOrRedirect(
        'Inicia sesión para recibir alertas cuando haya cancha libre.',
      )
    ) {
      return;
    }
    const availableDistricts = [
      ...new Set(
        this.venues()
          .map((v) => (v.distrito || '').trim())
          .filter(Boolean),
      ),
    ].sort((a, b) => a.localeCompare(b, 'es'));
    const availableSports = [...new Set(this.venues().flatMap((v) => this.getVenueSports(v)))].sort(
      (a, b) => a.localeCompare(b, 'es'),
    );
    this.dialog.open(VenueAlertDialog, {
      data: {
        mode: 'availability',
        distrito: this.distrito() !== 'all' ? this.distrito() : availableDistricts[0],
        initialFecha: this.fecha() || getLimaDate(),
        initialHora: this.hora() || '19:00',
        availableDistricts,
        availableSports,
      },
      width: '560px',
      maxWidth: '94vw',
      autoFocus: false,
    });
  }

  private showToast(message: string, _isAlert: boolean): void {
    this.toast.show(message, 2600);
  }
}
