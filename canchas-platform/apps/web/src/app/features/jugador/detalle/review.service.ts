import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '@env/environment';

export interface ReviewResponse {
  id: string;
  venueId?: string;
  sedeId?: string;
  playerName?: string;
  clienteNombre?: string;
  puntuacion: number;
  comentario: string;
  fecha?: string;
  canchaId?: number;
  canchaNombre?: string;
  verificada?: boolean;
}

export interface EligibleBookingDto {
  bookingId: string;
  courtId?: number;
  courtName?: string;
  fecha?: string;
  horario?: string;
}

export interface ReviewEligibilityResponse {
  canReview: boolean;
  eligibleBookings: EligibleBookingDto[];
  reason?: string;
}

export interface PublishReviewData {
  venueId: string;
  playerId: string;
  bookingId: string;
  puntuacion: number;
  comentario: string;
  playerName?: string;
}

@Injectable({ providedIn: 'root' })
export class ReviewService {
  private readonly http = inject(HttpClient);
  getByVenue(venueId: string | number): Observable<ReviewResponse[]> {
    return this.http.get<ReviewResponse[]>(`${environment.apiUrl}/reviews/sede/${venueId}`);
  }

  getByCourt(canchaId: string | number): Observable<ReviewResponse[]> {
    return this.http.get<ReviewResponse[]>(`${environment.apiUrl}/reviews/court/${canchaId}`);
  }

  getEligibility(venueId: string | number): Observable<ReviewEligibilityResponse> {
    return this.http.get<ReviewEligibilityResponse>(
      `${environment.apiUrl}/reviews/sede/${venueId}/eligibility`,
    );
  }

  publish(data: PublishReviewData): Observable<ReviewResponse> {
    return this.http.post<ReviewResponse>(`${environment.apiUrl}/reviews`, data);
  }
}
