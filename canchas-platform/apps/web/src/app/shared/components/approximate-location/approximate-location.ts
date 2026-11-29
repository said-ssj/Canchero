import { Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { ApproximateLocation } from '@core/services/approximate-location.service';

@Component({
  selector: 'app-approximate-location',
  imports: [MatButtonModule, MatIconModule],
  template: `<div class="location-actions">
      <button
        mat-stroked-button
        type="button"
        (click)="location.request()"
        [disabled]="location.pending()"
      >
        <mat-icon aria-hidden="true">location_on</mat-icon
        >{{
          location.pending()
            ? 'Buscando tu zona…'
            : location.area()
              ? 'Actualizar mi zona'
              : 'Buscar cerca de mí'
        }}
      </button>
      @if (location.area()) {
        <button mat-button type="button" (click)="location.clear()">Quitar ubicación</button>
      }
    </div>
    <p class="location-note" role="status">
      {{
        location.message() ||
          'Con tu permiso, usamos una ubicación aproximada para recomendar sedes cercanas. También puedes elegir la zona manualmente.'
      }}
    </p>`,
  styles: `
    :host {
      display: block;
    }
    .location-actions {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
    }
    button {
      border-radius: 4px;
    }
    .location-note {
      margin: 6px 0 0;
      font-size: 0.78rem;
      line-height: 1.5;
      color: var(--color-ink-600);
      max-width: 680px;
    }
  `,
})
export class ApproximateLocationControl {
  protected readonly location = inject(ApproximateLocation);
}
