import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { environment } from '@env/environment';
import { firstValueFrom } from 'rxjs';

export interface PublicTestimonial {
  readonly id: string;
  readonly authorName: string;
  readonly photoUrl: string;
  readonly quote: string;
  readonly venueName: string;
  readonly rating?: number;
}

export interface PublicSocialProofStats {
  readonly stage: 'early' | 'growth';
  readonly verifiedVenues: number;
  readonly verifiedCourts: number;
  readonly verifiedVenuesLima: number;
  readonly verifiedCourtsLima: number;
  readonly completedBookings: number;
  readonly registeredPlayers: number;
  readonly verifiedReviews: number;
  readonly testimonials: readonly PublicTestimonial[];
}

@Injectable({ providedIn: 'root' })
export class PublicSocialProofService {
  private readonly http = inject(HttpClient, { optional: true });
  private readonly url = `${environment.apiUrl}/catalog/public-stats`;

  readonly stats = signal<PublicSocialProofStats | null>(null);
  readonly loading = signal(false);
  readonly loaded = signal(false);

  async load(force = false): Promise<PublicSocialProofStats | null> {
    if (!this.http) {
      return null;
    }
    if (this.loaded() && !force && this.stats() !== null) {
      return this.stats();
    }
    this.loading.set(true);
    try {
      const data = await firstValueFrom(this.http.get<PublicSocialProofStats>(this.url));
      this.stats.set(data);
      this.loaded.set(true);
      return data;
    } catch {
      return null;
    } finally {
      this.loading.set(false);
    }
  }
}
