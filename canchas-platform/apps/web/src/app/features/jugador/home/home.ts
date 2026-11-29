import { IMAGE_LOADER, type ImageLoaderConfig, NgOptimizedImage } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router, RouterLink } from '@angular/router';
import { normalizeText } from '@core/models/search.model';
import { PublicSocialProofService } from '@core/services/public-social-proof.service';
import { DatabaseService } from '@core/supabase/database.service';
import { getLimaDate } from '@core/utils/availability.utils';
import { VenueAlertBell } from '@shared/components/venue-alert-bell/venue-alert-bell';
import { VenuesExplorerMap } from '@shared/components/venues-explorer-map/venues-explorer-map';
import type { Venue } from '@shared/models/venue.model';
import {
  buildAvailableSportsSummary,
  hasValidCoordinates,
  isVenueInLimaMetro,
} from '@shared/utils/peru-zones';

export interface HowItWorksStep {
  readonly step: number;
  readonly icon: string;
  readonly title: string;
  readonly description: string;
}

export interface HomeBenefit {
  readonly id: string;
  readonly icon: string;
  readonly accent: 'green' | 'orange';
  readonly title: string;
  readonly description: string;
  readonly link?: string;
  readonly linkLabel?: string;
}

export function sortFeaturedVenues(venues: Venue[]): Venue[] {
  const verified = venues.filter(
    (v) => v.verificada === true && Array.isArray(v.canchas) && v.canchas.some((c) => c.disponible),
  );
  return [...verified].sort((a, b) => {
    const scoreDiff = computeFeaturedScore(b) - computeFeaturedScore(a);
    if (scoreDiff !== 0) return scoreDiff;
    const reviewsDiff = (b.resenasCount ?? 0) - (a.resenasCount ?? 0);
    if (reviewsDiff !== 0) return reviewsDiff;
    const slotsDiff = (b.horariosLibresHoy ?? 0) - (a.horariosLibresHoy ?? 0);
    if (slotsDiff !== 0) return slotsDiff;
    return a.nombre.localeCompare(b.nombre, 'es');
  });
}

function computeFeaturedScore(venue: Venue): number {
  const hasRealReviews =
    (venue.resenasCount ?? 0) > 0 && Number.isFinite(venue.rating) && venue.rating > 0;
  const ratingScore = hasRealReviews ? Math.min(5, venue.rating) : 0;
  const availabilityScore = venue.disponibleHoy
    ? 2 + Math.min(venue.horariosLibresHoy ?? 0, 10) * 0.05
    : 0;
  return ratingScore + availabilityScore;
}

@Component({
  imports: [
    FormsModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatChipsModule,
    MatDatepickerModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule,
    MatTooltipModule,
    VenueAlertBell,
    VenuesExplorerMap,
    NgOptimizedImage,
  ],
  providers: [
    provideNativeDateAdapter(),
    {
      provide: IMAGE_LOADER,
      useValue: (config: ImageLoaderConfig) => {
        if (config.src === '/images/IMAGEN_FUTBOL.avif' && config.width) {
          return `/images/IMAGEN_FUTBOL-${config.width}.avif`;
        }
        return config.src;
      },
    },
  ],
  selector: 'app-home',
  styleUrl: './home.css',
  templateUrl: './home.html',
})
export class Home {
  private readonly db = inject(DatabaseService);
  private readonly router = inject(Router);
  private readonly socialProof = inject(PublicSocialProofService, { optional: true });

  constructor() {
    void this.socialProof?.load();
  }

  protected readonly fallbackImage = '/images/IMAGEN_FUTBOL-1024.avif';
  protected readonly fallbackVenueImg = '/images/venue-placeholder.svg';

  protected readonly howItWorksSteps: readonly HowItWorksStep[] = [
    {
      step: 1,
      icon: 'search',
      title: 'Busca',
      description: 'Elige tu distrito, deporte y fecha.',
    },
    {
      step: 2,
      icon: 'calendar_month',
      title: 'Reserva',
      description: 'Mira horarios libres y precios reales, sin llamadas.',
    },
    {
      step: 3,
      icon: 'check_circle',
      title: 'Paga y juega',
      description:
        'Paga en línea de forma segura con Mercado Pago y recibe tu confirmación al instante.',
    },
  ];

  protected readonly benefits: readonly HomeBenefit[] = [
    {
      id: 'canchas-verificadas',
      icon: 'verified_user',
      accent: 'green',
      title: 'Canchas verificadas',
      description:
        'Solo complejos reales que aprobaron nuestro proceso anti-fraude de identidad, local y titularidad.',
    },
    {
      id: 'pago-seguro',
      icon: 'shield',
      accent: 'orange',
      title: 'Pago seguro',
      description: 'La reserva se confirma al verificar la aprobación de Mercado Pago.',
    },
    {
      id: 'confirmacion-inmediata',
      icon: 'bolt',
      accent: 'green',
      title: 'Confirmación inmediata',
      description:
        'Recibe tu reserva confirmada y tu pase digital QR al instante en tu Itinerario.',
    },
    {
      id: 'precios-transparentes',
      icon: 'receipt_long',
      accent: 'orange',
      title: 'Precios transparentes',
      description: 'Ves la tarifa real por horario antes de pagar, sin cargos ocultos.',
    },
    {
      id: 'cancelacion-flexible',
      icon: 'event_available',
      accent: 'green',
      title: 'Cancelación flexible',
      description: 'Cancelación o reprogramación gratis hasta 24 horas antes del partido.',
    },
    {
      id: 'soporte-whatsapp',
      icon: 'support_agent',
      accent: 'orange',
      title: 'Soporte por WhatsApp',
      description:
        'Atención directa desde nuestro Centro de Ayuda para resolver dudas con tu reserva.',
      link: '/ayuda',
      linkLabel: 'Ir al Centro de Ayuda',
    },
  ];

  protected readonly isLoading = computed(() => this.db.catalogLoading());
  protected readonly catalogError = computed(() => this.db.catalogError());

  private readonly allPublicVenues = computed(() => this.db.getVenuesPublicos());
  protected readonly verifiedVenues = computed(() => sortFeaturedVenues(this.allPublicVenues()));
  protected readonly featuredVenues = computed(() => this.verifiedVenues().slice(0, 6));
  protected readonly showSkeleton = computed(
    () => this.isLoading() && this.featuredVenues().length === 0,
  );

  protected readonly sportCards = computed(() =>
    buildAvailableSportsSummary(
      this.verifiedVenues().length ? this.verifiedVenues() : this.allPublicVenues(),
    ),
  );

  protected readonly mapVenues = computed(() =>
    this.verifiedVenues().length ? this.verifiedVenues() : this.allPublicVenues(),
  );

  protected readonly hasMappableVenues = computed(() =>
    this.mapVenues().some((venue) => hasValidCoordinates(venue)),
  );

  protected readonly socialProofView = computed(() => {
    const server = this.socialProof?.stats() ?? null;
    const localVerified = this.verifiedVenues();
    const localCourts = localVerified.reduce(
      (sum, venue) => sum + (venue.canchas?.filter((c) => c.disponible).length ?? 0),
      0,
    );
    const localCourtsLima = localVerified
      .filter((venue) => isVenueInLimaMetro(venue))
      .reduce((sum, venue) => sum + (venue.canchas?.filter((c) => c.disponible).length ?? 0), 0);

    const verifiedCourts = server ? server.verifiedCourts : localCourts;
    const verifiedCourtsLima = server ? server.verifiedCourtsLima : localCourtsLima;
    const verifiedVenues = server ? server.verifiedVenues : localVerified.length;
    const completedBookings = server?.completedBookings ?? 0;
    const registeredPlayers = server?.registeredPlayers ?? 0;
    const verifiedReviews = server?.verifiedReviews ?? 0;
    const testimonials = (server?.testimonials ?? []).filter(
      (item) => Boolean(item.authorName?.trim()) && Boolean(item.quote?.trim()),
    );
    const stage: 'early' | 'growth' =
      server?.stage === 'growth' &&
      completedBookings >= 50 &&
      verifiedVenues >= 10 &&
      registeredPlayers >= 50
        ? 'growth'
        : 'early';

    let headline = '';
    if (stage === 'early') {
      if (verifiedCourtsLima > 0) {
        headline = `Estamos empezando con ${verifiedCourtsLima} ${verifiedCourtsLima === 1 ? 'cancha verificada' : 'canchas verificadas'} en Lima`;
      } else if (verifiedCourts > 0) {
        headline = `Estamos empezando con ${verifiedCourts} ${verifiedCourts === 1 ? 'cancha verificada' : 'canchas verificadas'} en Perú`;
      }
    }

    const visible = stage === 'growth' || Boolean(headline) || testimonials.length > 0;

    return {
      visible,
      stage,
      headline,
      verifiedCourts,
      verifiedVenues,
      completedBookings,
      registeredPlayers,
      verifiedReviews,
      testimonials,
    };
  });

  protected readonly featuredVenue = computed<Venue | undefined>(() => {
    const candidates = this.featuredVenues().length
      ? this.featuredVenues()
      : this.allPublicVenues();
    return candidates.find((v) => v.fotos.length > 0) ?? candidates[0];
  });

  protected optimizeImageUrl(url: string, width: number): string {
    const clean = url?.trim();
    if (!clean) return this.fallbackImage;
    try {
      const parsed = new URL(clean);
      if (parsed.hostname === 'images.unsplash.com') {
        parsed.searchParams.set('auto', 'format');
        parsed.searchParams.set('fit', 'crop');
        parsed.searchParams.set('fm', 'webp');
        parsed.searchParams.set('q', '70');
        parsed.searchParams.set('w', String(width));
        return parsed.toString();
      }
    } catch {
      /* Mantener rutas relativas o URLs locales tal cual */
    }
    return clean;
  }

  protected readonly heroImage = computed(() =>
    this.optimizeImageUrl(this.featuredVenue()?.fotos[0]?.trim() || this.fallbackImage, 640),
  );

  protected readonly availableDistricts = computed(() => {
    const source = this.verifiedVenues().length ? this.verifiedVenues() : this.allPublicVenues();
    return [
      ...new Set(source.map((v) => (v.distrito || '').trim()).filter((d) => d.length > 0)),
    ].sort((a, b) => a.localeCompare(b, 'es'));
  });

  protected readonly availableSports = computed(() => {
    const source = this.verifiedVenues().length ? this.verifiedVenues() : this.allPublicVenues();
    const sports = new Set<string>();
    for (const venue of source) {
      for (const c of venue.canchas) {
        if (!c.disponible) continue;
        const label = (c.formato || c.tipo || '').trim();
        if (label) sports.add(label);
      }
    }
    return [...sports].sort((a, b) => a.localeCompare(b, 'es'));
  });

  protected readonly searchDistrito = signal('');
  protected readonly searchDeporte = signal('');
  protected readonly searchFecha = signal<Date | null>(null);
  protected readonly searchHora = signal('');
  protected readonly minDate = new Date(new Date().setHours(0, 0, 0, 0));

  protected readonly hourOptions = Array.from({ length: 16 }, (_, idx) => {
    const h = idx + 8;
    const hh = String(h).padStart(2, '0');
    const end = h + 1 === 24 ? '00' : String(h + 1).padStart(2, '0');
    return { value: `${hh}:00`, label: `${hh}:00 - ${end}:00` };
  });

  protected submitQuickSearch(): void {
    const queryParams: Record<string, string> = {};
    const distrito = this.searchDistrito().trim();
    const deporte = this.searchDeporte().trim();
    const fechaDate = this.searchFecha();
    const hora = this.searchHora().trim();

    if (distrito) queryParams['distrito'] = distrito;
    if (deporte) {
      queryParams['deporte'] = deporte;
      const mappedFormato = this.mapSportToFormato(deporte);
      if (mappedFormato) queryParams['formato'] = mappedFormato;
    }
    if (fechaDate) {
      queryParams['fecha'] = this.formatIsoDate(fechaDate);
    } else if (hora) {
      queryParams['fecha'] = getLimaDate();
    }
    if (hora) queryParams['hora'] = hora;

    void this.router.navigate(['/sedes'], { queryParams });
  }

  protected clearQuickSearch(): void {
    this.searchDistrito.set('');
    this.searchDeporte.set('');
    this.searchFecha.set(null);
    this.searchHora.set('');
  }

  protected hasActiveQuickSearch = computed(
    () =>
      Boolean(this.searchDistrito()) ||
      Boolean(this.searchDeporte()) ||
      Boolean(this.searchFecha()) ||
      Boolean(this.searchHora()),
  );

  protected getVenueSports(venue: Venue): string[] {
    const list: string[] = [];
    for (const c of venue.canchas) {
      if (!c.disponible) continue;
      const sport = (c.formato || c.tipo || '').trim();
      if (sport && !list.includes(sport)) {
        list.push(sport);
      }
    }
    return list;
  }

  protected hasReviews(venue: Venue): boolean {
    return (venue.resenasCount ?? 0) > 0 && Number.isFinite(venue.rating) && venue.rating > 0;
  }

  protected formatPrice(price: number): string {
    const val = Number(price || 0);
    return Number.isInteger(val) ? String(val) : val.toFixed(2);
  }

  protected hasCustomPhoto(venue: Venue): boolean {
    const photo = venue.fotos?.[0]?.trim();
    return Boolean(photo) && !photo!.includes('venue-placeholder');
  }

  protected retryCatalog(): void {
    void this.db.refreshCatalogo();
  }

  protected onImageError(event: Event): void {
    const image = event.target as HTMLImageElement;
    if (image.getAttribute('src') !== this.fallbackImage) image.src = this.fallbackImage;
  }

  protected onVenueCardImageError(event: Event): void {
    const image = event.target as HTMLImageElement;
    if (image.getAttribute('src') !== this.fallbackVenueImg) image.src = this.fallbackVenueImg;
  }

  private formatIsoDate(date: Date): string {
    const y = date.getFullYear();
    const m = String(date.getMonth() + 1).padStart(2, '0');
    const d = String(date.getDate()).padStart(2, '0');
    return `${y}-${m}-${d}`;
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
}
