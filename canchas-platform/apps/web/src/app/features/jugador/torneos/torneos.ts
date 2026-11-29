import { HttpClient } from '@angular/common/http';
import { Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { AuthService } from '@core/auth/auth.service';
import { environment } from '@env/environment';
import { firstValueFrom } from 'rxjs';

export interface TournamentInterestResponse {
  readonly registered: boolean;
  readonly alreadyRegistered: boolean;
  readonly deporte: string;
  readonly message: string;
}

@Component({
  standalone: true,
  selector: 'app-torneos',
  imports: [
    FormsModule,
    RouterLink,
    MatButtonModule,
    MatCardModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule,
  ],
  templateUrl: './torneos.html',
  styleUrl: './torneos.css',
})
export class TorneosPage {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);

  protected readonly sports = [
    'Fútbol 5',
    'Fútbol 7',
    'Fútbol 11',
    'Vóley',
    'Básquet',
    'Pádel',
    'Tenis',
    'Otro',
  ] as const;

  protected readonly correo = signal(this.auth.currentUser()?.email || '');
  protected readonly deporte = signal('Fútbol 7');
  protected readonly submitting = signal(false);
  protected readonly successMessage = signal('');
  protected readonly errorMessage = signal('');

  protected async submit(): Promise<void> {
    if (this.submitting()) return;
    this.errorMessage.set('');
    this.successMessage.set('');

    const cleanEmail = this.correo().trim();
    const selectedSport = this.deporte().trim();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(cleanEmail)) {
      this.errorMessage.set('Ingresa un correo electrónico válido para avisarte.');
      return;
    }
    if (!selectedSport) {
      this.errorMessage.set('Selecciona el deporte en el que deseas participar.');
      return;
    }

    this.submitting.set(true);
    try {
      const resp = await firstValueFrom(
        this.http.post<TournamentInterestResponse>(`${environment.apiUrl}/tournaments/interest`, {
          correo: cleanEmail,
          deporte: selectedSport,
        }),
      );
      this.successMessage.set(
        resp.message ||
          `¡Listo! Te avisaremos apenas abramos inscripciones para torneos de ${selectedSport}.`,
      );
    } catch (err: any) {
      this.errorMessage.set(
        err?.error?.message ||
          err?.error?.error ||
          'No pudimos registrar tu interés ahora. Intenta nuevamente en unos minutos.',
      );
    } finally {
      this.submitting.set(false);
    }
  }
}
