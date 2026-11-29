import { VenuePreferences } from '@core/services/venue-preferences.service';
import { Component, computed, DestroyRef, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { toSignal } from '@angular/core/rxjs-interop';
import { finalize } from 'rxjs';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { VenueWeather } from '@shared/components/venue-weather/venue-weather';
import { VenueMap } from '@shared/components/venue-map/venue-map';
import { ProfileHeader } from '@shared/components/profile-header/profile-header';
import { OwnerIdentity } from '@shared/components/profile-header/owner-identity';
import { VenueAlertBell } from '@shared/components/venue-alert-bell/venue-alert-bell';
import { VenueAlertDialog } from '@shared/components/venue-alert-dialog/venue-alert-dialog';
import type { VenueDayHours } from '@shared/models/venue-hours.model';
import { DatabaseService } from '@core/supabase/database.service';
import { SeoService } from '@core/services/seo.service';
import { CourtFilterService } from '@core/services/court-filter.service';
import { MapsService } from '@core/services/maps.service';
import { ToastService } from '@core/services/toast.service';
import { VenueAlertsService } from '@core/services/venue-alerts.service';
import {
  ReviewService,
  type ReviewEligibilityResponse,
  type ReviewResponse,
} from './review.service';
import { AuthService } from '@core/auth/auth.service';
import { CourtReportService } from '@core/services/court-report.service';
import type { Venue } from '@shared/models/venue.model';
import type { Court } from '@shared/models/court.model';

export interface Review {
  id: string;
  author: string;
  rating: number;
  text: string;
  matchCount: number;
  verificada: boolean;
  courtName?: string;
}

interface ReservationMatch {
  id: number;
  fecha: string;
}

interface TimeSlot {
  hora: string;
  disponible: boolean;
}

@Component({
  imports: [
    RouterLink,
    VenueWeather,
    VenueMap,
    ProfileHeader,
    OwnerIdentity,
    VenueAlertBell,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule,
    MatProgressSpinnerModule,
    MatProgressBarModule,
    MatTooltipModule,
  ],
  selector: 'app-detalle',
  styleUrl: './detalle.css',
  templateUrl: './detalle.html',
})
export class Detalle {
  protected readonly preferences = inject(VenuePreferences);
  private readonly route = inject(ActivatedRoute);
  private readonly routeParams = toSignal(this.route.paramMap, {
    initialValue: this.route.snapshot.paramMap,
  });
  private readonly router = inject(Router);
  private readonly db = inject(DatabaseService);
  private readonly reviewService = inject(ReviewService);
  private readonly auth = inject(AuthService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly courtFilters = inject(CourtFilterService);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly mapsService = inject(MapsService);
  private readonly toast = inject(ToastService);
  protected readonly venueAlerts = inject(VenueAlertsService);
  private readonly dialog = inject(MatDialog);
  private readonly courtReportService = inject(CourtReportService, { optional: true });
  private readonly seo = inject(SeoService, { optional: true });
  protected readonly comoLlegarModalOpen = signal(false);
  protected readonly venueHours = signal<VenueDayHours[]>([]);
  protected readonly hoursLoading = signal(false);
  protected readonly hoursError = signal(false);
  private hoursRequest = 0;
  protected readonly dayNames = [
    'Domingo',
    'Lunes',
    'Martes',
    'Miércoles',
    'Jueves',
    'Viernes',
    'Sábado',
  ];
  protected readonly orderedHours = computed(() =>
    [...this.venueHours()].sort((a, b) => ((a.diaSemana + 6) % 7) - ((b.diaSemana + 6) % 7)),
  );
  protected readonly coordinates = computed(() => {
    const source = this.db.sedes().find((sede) => String(sede.id) === this.venue()?.id);
    if (
      source?.latitud == null ||
      source?.longitud == null ||
      source.latitud === '' ||
      source.longitud === ''
    )
      return null;
    const lat = Number(source.latitud),
      lng = Number(source.longitud);
    return Number.isFinite(lat) &&
      Number.isFinite(lng) &&
      Math.abs(lat) <= 90 &&
      Math.abs(lng) <= 180
      ? { lat, lng }
      : null;
  });
  protected readonly whatsappUrl = computed(() => {
    let number = this.venue()?.telefono?.replace(/\D/g, '') ?? '';
    if (/^9\d{8}$/.test(number)) number = '51' + number;
    return /^\d{10,15}$/.test(number) ? `https://wa.me/${number}` : null;
  });

  protected readonly reportModalOpen = signal(false);
  protected readonly reportCancha = signal<Court | null>(null);
  protected readonly reportTipo = signal<string>('ILUMINACION');
  protected readonly reportDescripcion = signal<string>('');
  protected readonly reportPrioridad = signal<string>('MEDIA');
  protected readonly reportSubmitting = signal(false);
  protected readonly reportSuccessMessage = signal<string | null>(null);
  protected readonly reportErrorMessage = signal<string | null>(null);

  protected readonly safeMapUrl = computed<SafeResourceUrl>(() => {
    const coords = this.coordinates();
    const url = coords
      ? this.mapsService.getEmbedMapUrl(coords.lat, coords.lng, 16, 'satellite')
      : 'about:blank';
    return this.sanitizer.bypassSecurityTrustResourceUrl(url);
  });

  constructor() {
    void (this.db as Partial<DatabaseService>).ensureOperationalData?.();
    this.destroyRef.onDestroy(() => {
      this.seo?.clearJsonLd('venue-sports-location');
    });

    effect(() => {
      const current = this.venue();
      const user = this.auth.currentUser();
      if (current) {
        this.carouselIdx.set(0);
        this.comoLlegarModalOpen.set(false);
        this.reviewModalOpen.set(false);
        this.loadReviews(current.id);
        this.loadReviewEligibility(current.id, Boolean(user));
        void this.loadHours(current.id);
        this.updateVenueSeo(current);
      }
    });

    effect(() => {
      const canchas = this.filteredCanchas();
      const currentId = this.selectedCourtId();
      if (currentId && !canchas.some((c) => c.id === currentId)) {
        this.selectedCourtId.set('');
      }
    });
  }

  protected readonly venue = computed<Venue | undefined>(() => {
    const id = this.routeParams().get('id');
    return id ? this.db.getVenueDetalle(id) : undefined;
  });

  protected readonly carouselIdx = signal(0);
  protected readonly favorito = computed(() =>
    this.preferences.favorites().has(this.venue()?.id || ''),
  );
  protected readonly venueSports = computed(() => {
    const list: string[] = [];
    for (const c of this.venue()?.canchas ?? []) {
      const label = (c.formato || c.tipo || '').trim();
      if (label && !list.includes(label)) list.push(label);
    }
    return list;
  });
  protected readonly selectedCourtId = signal<string>('');

  protected readonly selectedDateLabel = signal('Hoy (Vie)');
  protected readonly selectedTimeLabel = signal('19:00 - 20:00');
  protected readonly galleryOpen = signal(false);

  protected readonly toastText = signal('');
  protected readonly toastVisible = signal(false);

  protected readonly reviews = signal<Review[]>([]);
  protected readonly reviewsLoading = signal(false);
  protected readonly reviewsLoadError = signal('');
  private reviewsRequest = 0;
  private eligibilityRequest = 0;
  protected readonly reviewEligibility = signal<ReviewEligibilityResponse | null>(null);
  protected readonly reviewEligibilityLoading = signal(false);
  protected readonly reviewModalOpen = signal(false);
  protected readonly reviewStars = signal(5);
  protected readonly reviewText = signal('');
  protected readonly reviewSubmitting = signal(false);
  protected readonly reviewError = signal('');

  protected readonly reviewsAvg = computed<number>(() => {
    const items = this.reviews();
    if (items.length === 0) {
      return 0;
    }
    return items.reduce((sum, review) => sum + review.rating, 0) / items.length;
  });

  protected readonly ratingDisplay = computed<string>(() => this.reviewsAvg().toFixed(1));

  protected readonly reviewCount = computed(
    () => `(${this.reviews().length} ${this.reviews().length === 1 ? 'opinión' : 'opiniones'})`,
  );

  protected readonly canReview = computed<boolean>(() => {
    const venue = this.venue();
    const user = this.auth.currentUser();
    if (!venue || !user) return false;
    const serverEligibility = this.reviewEligibility();
    if (serverEligibility !== null) {
      return serverEligibility.canReview;
    }
    if (typeof this.reviewService.getEligibility !== 'function') {
      return this.reservasJugadasDe(venue).length > 0;
    }
    return false;
  });

  private toastTimer: ReturnType<typeof setTimeout> | undefined;

  protected readonly fechas = ['Hoy (Vie)', 'Mañana (Sáb)', 'Dom 03'];

  protected readonly horarios: TimeSlot[] = [
    { hora: '18:00 - 19:00', disponible: true },
    { hora: '19:00 - 20:00', disponible: true },
    { hora: '20:00 - 21:00', disponible: false },
    { hora: '21:00 - 22:00', disponible: true },
  ];

  protected readonly isLoading = computed(() => this.db.catalogLoading());
  protected readonly fallbackVenueImg = '/images/venue-placeholder.svg';

  /** Si la foto guardada no carga, muestra el marcador local en vez del ícono roto. */
  protected onImgError(event: Event): void {
    const img = event.target as HTMLImageElement;
    if (img && img.getAttribute('src') !== this.fallbackVenueImg) img.src = this.fallbackVenueImg;
  }

  protected readonly heroImages = computed<string[]>(() => {
    const v = this.venue();
    const source = this.db.sedes().find((sede) => String(sede.id) === v?.id);
    return [
      ...new Set(
        [
          source?.imagen_url,
          ...(Array.isArray(source?.fotos) ? source.fotos : []),
          ...(v?.canchas.map((court) => court.foto) ?? []),
        ].filter((photo): photo is string => typeof photo === 'string' && !!photo.trim()),
      ),
    ];
  });

  protected readonly currentHero = computed<string>(() => {
    const images = this.heroImages();
    return images[this.carouselIdx()] ?? images[0] ?? '';
  });

  protected readonly heroCaption = computed<string>(() => this.venue()?.nombre ?? '');

  protected readonly filteredCanchas = computed<Court[]>(() => {
    const all = this.venue()?.canchas ?? [];
    return all.filter((cancha) => this.courtFilters.matchesCourt(cancha));
  });

  protected readonly selectedCourt = computed<Court | undefined>(() => {
    return this.filteredCanchas().find((cancha) => cancha.id === this.selectedCourtId());
  });

  protected readonly availableCount = computed(
    () => this.filteredCanchas().filter((cancha) => cancha.disponible).length,
  );

  protected readonly tarifaDisplay = computed<string>(() => {
    const court = this.selectedCourt();
    const price = court ? court.precioHora : (this.venue()?.precioBase ?? 0);
    return `S/. ${price}`;
  });

  protected readonly losaName = computed(() => this.selectedCourt()?.nombre ?? '');
  protected readonly summaryTime = computed(
    () => `${this.selectedDateLabel()} • ${this.selectedTimeLabel()}`,
  );

  protected readonly summaryTotal = computed<string>(() => {
    const court = this.selectedCourt();
    const price = court ? court.precioHora : (this.venue()?.precioBase ?? 0);
    return `S/. ${price.toFixed(2)}`;
  });

  protected capitalize(value: string): string {
    return value
      .split(' ')
      .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
      .join(' ');
  }

  protected initialsOf(nombre: string): string {
    return (
      nombre
        .trim()
        .split(/\s+/)
        .slice(0, 2)
        .map((part) => part.charAt(0).toUpperCase())
        .join('') || 'U'
    );
  }

  private loadReviewEligibility(venueId: string, loggedIn: boolean): void {
    const request = ++this.eligibilityRequest;
    if (!loggedIn || typeof this.reviewService.getEligibility !== 'function') {
      this.reviewEligibility.set(null);
      this.reviewEligibilityLoading.set(false);
      return;
    }
    this.reviewEligibilityLoading.set(true);
    const current = () => request === this.eligibilityRequest && this.venue()?.id === venueId;
    this.reviewService
      .getEligibility(venueId)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          if (current()) this.reviewEligibilityLoading.set(false);
        }),
      )
      .subscribe({
        next: (resp) => {
          if (current()) this.reviewEligibility.set(resp);
        },
        error: () => {
          if (current()) this.reviewEligibility.set(null);
        },
      });
  }

  private loadReviews(venueId: string): void {
    const request = ++this.reviewsRequest;
    this.reviews.set([]);
    this.reviewsLoadError.set('');
    this.reviewsLoading.set(true);
    const current = () => request === this.reviewsRequest && this.venue()?.id === venueId;
    this.reviewService
      .getByVenue(venueId)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => {
          if (current()) this.reviewsLoading.set(false);
        }),
      )
      .subscribe({
        next: (responses) => {
          if (current()) this.reviews.set(this.toReviews(responses));
        },
        error: () => {
          if (current()) this.reviewsLoadError.set('No se pudieron cargar las opiniones.');
        },
      });
  }

  protected async loadHours(venueId: string): Promise<void> {
    const request = ++this.hoursRequest;
    this.venueHours.set([]);
    this.hoursLoading.set(true);
    this.hoursError.set(false);
    try {
      const hours = await this.db.cargarHorariosSede(Number(venueId));
      if (request === this.hoursRequest) this.venueHours.set(hours);
    } catch {
      if (request === this.hoursRequest) this.hoursError.set(true);
    } finally {
      if (request === this.hoursRequest) this.hoursLoading.set(false);
    }
  }

  protected retryReviews(): void {
    const venue = this.venue();
    if (venue) this.loadReviews(venue.id);
  }

  private toReviews(responses: ReviewResponse[]): Review[] {
    const count = this.reservasJugadasDe(this.venue() ?? ({} as Venue)).length || 1;
    return responses.map((response) => ({
      id: response.id,
      author: response.playerName || response.clienteNombre || 'Jugador Canchero',
      rating: response.puntuacion,
      text: response.comentario,
      matchCount: count,
      verificada: response.verificada ?? true,
      courtName: response.canchaNombre || undefined,
    }));
  }

  protected mapsUrl(venue: Venue): string {
    const lat = venue.latitud != null ? Number(venue.latitud) : -14.06778;
    const lng = venue.longitud != null ? Number(venue.longitud) : -75.72861;
    return this.mapsService.getGoogleMapsDirectionsUrl(lat, lng);
  }

  protected abrirComoLlegar(): void {
    if (!this.coordinates()) return;
    this.comoLlegarModalOpen.set(true);
  }

  protected irDirectoRutaNavegable(): void {
    const coords = this.coordinates();
    if (!coords) return;
    const target = this.mapsService.getGoogleMapsDirectionsUrl(coords.lat, coords.lng);
    window.open(target, '_blank', 'noopener,noreferrer');
    this.comoLlegarModalOpen.set(false);
  }

  protected closeComoLlegarModal(event?: Event): void {
    if (event && (event.target as HTMLElement).closest('.modal-window-classic')) {
      return;
    }
    this.comoLlegarModalOpen.set(false);
  }

  protected closeComoLlegarModalDirect(): void {
    this.comoLlegarModalOpen.set(false);
  }

  protected copiarCoordenadas(venue: Venue): void {
    const coords = this.coordinates();
    if (!coords || venue.id !== this.venue()?.id) return;
    const { lat, lng } = coords;
    navigator.clipboard?.writeText(`${lat}, ${lng}`).then(() => {
      this.showToast('Coordenadas GPS copiadas al portapapeles');
    });
  }

  protected nextHeroImage(): void {
    const count = Math.max(this.heroImages().length, 1);
    this.carouselIdx.set((this.carouselIdx() + 1) % count);
  }

  protected prevHeroImage(): void {
    const count = Math.max(this.heroImages().length, 1);
    this.carouselIdx.set((this.carouselIdx() - 1 + count) % count);
  }

  protected goToHeroImage(index: number): void {
    this.carouselIdx.set(index);
  }

  protected async toggleFavorite(): Promise<void> {
    const id = this.venue()?.id;
    if (id && (await this.preferences.toggleFavorite(id)))
      this.showToast(
        this.favorito() ? 'Sede guardada en tus favoritos' : 'Sede eliminada de favoritos',
      );
  }
  protected openAvailabilityAlertDialog(): void {
    const v = this.venue();
    if (!v) return;
    if (
      !this.venueAlerts.requireLoginOrRedirect(
        'Inicia sesión para recibir avisos cuando haya cancha libre.',
      )
    ) {
      return;
    }
    this.dialog.open(VenueAlertDialog, {
      data: {
        mode: 'availability',
        venueId: v.id,
        venueName: v.nombre,
        distrito: v.distrito,
        ciudad: v.ciudad,
        sports: this.venueSports(),
      },
      width: '560px',
      maxWidth: '94vw',
      autoFocus: false,
    });
  }

  protected selectLosa(court: Court): void {
    if (!court.disponible) return;
    this.selectedCourtId.set(court.id);
    const venue = this.venue();
    if (!venue) {
      return;
    }
    void this.router.navigate(['/checkout'], {
      queryParams: {
        courtId: court.id,
      },
    });
  }

  protected selectDate(label: string): void {
    this.selectedDateLabel.set(label);
  }

  protected selectTimeSlot(hora: string): void {
    this.selectedTimeLabel.set(hora);
  }

  protected goToBookingFlow(): void {
    const venue = this.venue();
    const court = this.selectedCourt();
    if (!venue || !court || !court.disponible) {
      return;
    }
    void this.router.navigate(['/checkout'], {
      queryParams: {
        courtId: court.id,
      },
    });
  }

  protected openPhotoModal(): void {
    this.galleryOpen.set(true);
  }

  protected closePhotoModal(event: Event): void {
    if ((event.target as HTMLElement).id === 'photoGalleryModal') {
      this.galleryOpen.set(false);
    }
  }

  protected closePhotoModalDirect(): void {
    this.galleryOpen.set(false);
  }

  protected openReviewModal(): void {
    if (this.reviewSubmitting()) return;
    this.reviewError.set('');
    this.reviewStars.set(5);
    this.reviewText.set('');
    this.reviewModalOpen.set(true);
  }

  protected setReviewStars(stars: number): void {
    this.reviewStars.set(stars);
  }

  protected onReviewInput(event: Event): void {
    const target = event.target as HTMLTextAreaElement | null;
    this.reviewText.set(target?.value ?? '');
  }

  protected closeReviewModal(event: Event): void {
    if ((event.target as HTMLElement).closest('.modal-window-classic')) {
      return;
    }
    this.reviewModalOpen.set(false);
  }

  protected closeReviewModalDirect(): void {
    this.reviewModalOpen.set(false);
  }

  protected submitReview(): void {
    const venue = this.venue();
    const text = this.reviewText().trim();
    const user = this.auth.currentUser();
    if (!venue || text.length < 10 || !user || this.reviewSubmitting()) {
      return;
    }
    const eligibleBookingId = this.reviewEligibility()?.eligibleBookings?.[0]?.bookingId;
    const jugados = eligibleBookingId ? [] : this.reservasJugadasDe(venue);
    const reservaId = eligibleBookingId || (jugados[0] ? String(jugados[0].id) : '');
    if (!reservaId) {
      this.reviewError.set('Solo puede calificar quien jugó una reserva completada en esta sede.');
      return;
    }
    this.reviewSubmitting.set(true);
    this.reviewError.set('');
    const sameContext = () =>
      this.auth.currentUser()?.id === user.id && this.venue()?.id === venue.id;
    this.reviewService
      .publish({
        venueId: venue.id,
        playerId: user.id,
        playerName: user.nombre,
        bookingId: reservaId,
        puntuacion: this.reviewStars(),
        comentario: text,
      })
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        finalize(() => this.reviewSubmitting.set(false)),
      )
      .subscribe({
        next: (saved) => {
          if (!sameContext()) return;
          if (!saved?.id) {
            this.reviewError.set('El servidor no confirmo la publicacion de la opinion.');
            return;
          }
          const [review] = this.toReviews([saved]);
          this.reviews.update((prev) => [review, ...prev.filter((item) => item.id !== review.id)]);
          this.reviewModalOpen.set(false);
          this.loadReviewEligibility(venue.id, true);
          this.showToast('Gracias. Tu opinión fue publicada.');
        },
        error: (error) => {
          if (!sameContext()) return;
          const messages: Record<number, string> = {
            401: 'Tu sesion vencio. Inicia sesion para publicar.',
            403: 'No tienes permiso para calificar esta reserva.',
            409: 'Esta reserva ya tiene una opinion o no se puede publicar ahora.',
          };
          this.reviewError.set(
            messages[error?.status] ?? 'No se pudo publicar la opinion. Intenta nuevamente.',
          );
        },
      });
  }

  protected ratingStars(rating: number): number[] {
    const count = Math.max(0, Math.min(5, Math.round(rating)));
    return Array.from({ length: count }, (_, index) => index + 1);
  }

  private reservasJugadasDe(venue: Venue): ReservationMatch[] {
    const currentUser = this.auth.currentUser();
    if (!currentUser) {
      return [];
    }
    const jugador = this.db
      .usuarios()
      .find(
        (u) =>
          String(u.id_usuario ?? u.id) === String(currentUser.id) ||
          (!!currentUser.email &&
            (u.correo || u.email || '').toLowerCase() === currentUser.email.toLowerCase()),
      );
    if (!jugador) {
      return [];
    }
    const canchaIds = this.db
      .canchas()
      .filter((c) => String(c.sede_id) === String(venue.id))
      .map((c) => c.id);
    return this.db
      .reservas()
      .filter(
        (r) =>
          r.usuario_id === jugador.id &&
          r.estado === 'completada' &&
          canchaIds.includes(r.cancha_id),
      )
      .map((r) => ({ id: r.id, fecha: r.fecha }));
  }

  private showToast(message: string): void {
    this.toastText.set(message);
    this.toastVisible.set(true);
    this.toast.show(message, 3000);
    if (this.toastTimer) {
      clearTimeout(this.toastTimer);
    }
    this.toastTimer = setTimeout(() => this.toastVisible.set(false), 3000);
  }

  /* ================= COMPARTIR SEDE Y CANCHAS ================= */
  protected async compartirSede(venue: any): Promise<void> {
    const url = typeof window !== 'undefined' ? window.location.href : '';
    const title = venue?.nombre ? `Sede ${venue.nombre} en Canchero` : 'Sede deportiva en Canchero';
    if (typeof navigator !== 'undefined' && navigator.share) {
      try {
        await navigator.share({
          title,
          text: `¡Reserva tu cancha en ${venue?.nombre || 'Canchero'}!`,
          url,
        });
        return;
      } catch {
        // Fallback al portapapeles si el usuario cancela o no es compatible
      }
    }
    if (typeof navigator !== 'undefined' && navigator.clipboard) {
      try {
        await navigator.clipboard.writeText(url);
        this.showToast('¡Enlace de la sede copiado al portapapeles!');
      } catch {
        this.showToast('No se pudo copiar el enlace.');
      }
    }
  }

  protected async compartirCancha(cancha: Court, venue: any): Promise<void> {
    const baseUrl = typeof window !== 'undefined' ? window.location.origin : '';
    const url = `${baseUrl}/sedes/${venue?.id || ''}?cancha=${cancha.id}`;
    const title = `${cancha.nombre} - ${venue?.nombre || 'Canchero'}`;
    if (typeof navigator !== 'undefined' && navigator.share) {
      try {
        await navigator.share({
          title,
          text: `¡Mira la cancha ${cancha.nombre} en ${venue?.nombre || 'Canchero'}!`,
          url,
        });
        return;
      } catch {
        // Fallback al portapapeles
      }
    }
    if (typeof navigator !== 'undefined' && navigator.clipboard) {
      try {
        await navigator.clipboard.writeText(url);
        this.showToast(`¡Enlace de la cancha ${cancha.nombre} copiado al portapapeles!`);
      } catch {
        this.showToast('No se pudo copiar el enlace.');
      }
    }
  }

  /* ================= REPORTE DE INCIDENCIAS EN CANCHAS ================= */
  protected abrirModalReporteDesdeSede(): void {
    const v = this.venue();
    if (!v || !v.canchas || v.canchas.length === 0) {
      this.showToast('Esta sede no tiene canchas registradas para reportar.');
      return;
    }
    const currentId = this.selectedCourtId();
    const defaultCourt = v.canchas.find((c) => c.id === currentId) || v.canchas[0];
    this.abrirModalReporte(defaultCourt);
  }

  private updateVenueSeo(venue: Venue): void {
    if (!this.seo) return;
    const sports = this.venueSports();
    const sportsText = sports.length ? sports.join(', ') : 'canchas deportivas';
    const location = venue.ciudad ? `${venue.distrito}, ${venue.ciudad}` : venue.distrito;
    const firstPhoto = venue.fotos?.find((f) => Boolean(f?.trim()) && !f.includes('placeholder'));
    const canonicalPath = `/sedes/${venue.id}`;
    const priceText = `Desde S/ ${venue.precioBase}/hora`;

    this.seo.update({
      title: `${venue.nombre} en ${venue.distrito} | Canchero`,
      description: `Reserva ${sportsText} en ${venue.nombre} (${location}). ${priceText} con confirmación inmediata.`,
      canonicalPath,
      image: firstPhoto,
    });

    const ld: Record<string, unknown> = {
      '@context': 'https://schema.org',
      '@type': 'SportsActivityLocation',
      name: venue.nombre,
      url: `https://canchero-iota.vercel.app${canonicalPath}`,
      description:
        venue.descripcion?.trim() ||
        `Complejo deportivo con ${sportsText} disponible en ${location}.`,
      address: {
        '@type': 'PostalAddress',
        streetAddress: venue.direccion || location,
        addressLocality: venue.distrito,
        addressRegion: venue.ciudad || 'Lima',
        addressCountry: 'PE',
      },
      priceRange: priceText,
    };

    if (firstPhoto) {
      ld['image'] = firstPhoto;
    }
    if (sports.length > 0) {
      ld['sport'] = sports;
    }
    const coords = this.coordinates();
    if (coords) {
      ld['geo'] = {
        '@type': 'GeoCoordinates',
        latitude: coords.lat,
        longitude: coords.lng,
      };
    }
    if ((venue.resenasCount ?? 0) > 0 && Number.isFinite(venue.rating) && venue.rating > 0) {
      ld['aggregateRating'] = {
        '@type': 'AggregateRating',
        ratingValue: Number(venue.rating.toFixed(1)),
        reviewCount: venue.resenasCount,
      };
    }

    this.seo.setJsonLd('venue-sports-location', ld);
  }

  protected cambiarCanchaReporte(courtId: string): void {
    const v = this.venue();
    if (!v || !v.canchas) return;
    const match = v.canchas.find((c) => c.id === courtId);
    if (match) {
      this.reportCancha.set(match);
    }
  }

  protected abrirModalReporte(cancha: Court): void {
    if (!this.auth.currentUser()) {
      void this.router.navigate(['/login'], { queryParams: { returnUrl: this.router.url } });
      return;
    }
    this.reportCancha.set(cancha);
    this.reportTipo.set('ILUMINACION');
    this.reportDescripcion.set('');
    this.reportPrioridad.set('MEDIA');
    this.reportSuccessMessage.set(null);
    this.reportErrorMessage.set(null);
    this.reportModalOpen.set(true);
  }

  protected cerrarModalReporte(): void {
    this.reportModalOpen.set(false);
    this.reportCancha.set(null);
    this.reportSuccessMessage.set(null);
    this.reportErrorMessage.set(null);
  }

  protected enviarReporteCancha(): void {
    const cancha = this.reportCancha();
    if (!cancha || !this.courtReportService) return;
    const desc = this.reportDescripcion().trim();
    if (desc.length < 5) {
      this.reportErrorMessage.set('La descripción debe tener al menos 5 caracteres.');
      return;
    }
    this.reportSubmitting.set(true);
    this.reportErrorMessage.set(null);
    const canchaIdNumeric =
      cancha.id_cancha ||
      (typeof cancha.id === 'string'
        ? parseInt(cancha.id.replace(/\D/g, '') || '0', 10)
        : Number(cancha.id));
    this.courtReportService
      .createReport({
        canchaId: canchaIdNumeric,
        tipoProblema: this.reportTipo(),
        descripcion: desc,
        prioridad: this.reportPrioridad(),
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (resp) => {
          this.reportSubmitting.set(false);
          this.reportSuccessMessage.set(
            `Reporte #${resp.id} registrado con éxito. La sede "${resp.nombreSede}" ha recibido la notificación.`,
          );
        },
        error: (err) => {
          this.reportSubmitting.set(false);
          this.reportErrorMessage.set(
            err?.error?.message || 'No se pudo registrar el reporte. Inténtalo nuevamente.',
          );
        },
      });
  }
}
