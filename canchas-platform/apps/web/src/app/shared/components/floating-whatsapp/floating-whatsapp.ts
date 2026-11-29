import { Component, computed, input } from '@angular/core';
import { MatTooltipModule } from '@angular/material/tooltip';
import { environment } from '@env/environment';

@Component({
  standalone: true,
  selector: 'app-floating-whatsapp',
  imports: [MatTooltipModule],
  template: `
    @if (whatsappHref(); as href) {
      <a
        [href]="href"
        target="_blank"
        rel="noopener noreferrer"
        class="floating-whatsapp-fab"
        aria-label="Chatear con Canchero por WhatsApp"
        matTooltip="Soporte por WhatsApp"
      >
        <svg viewBox="0 0 24 24" width="26" height="26" aria-hidden="true" fill="currentColor">
          <path
            d="M12.04 2C6.58 2 2.13 6.45 2.13 11.91c0 1.75.46 3.45 1.32 4.95L2.05 22l5.25-1.38c1.45.79 3.08 1.21 4.74 1.21 5.46 0 9.91-4.45 9.91-9.91C21.95 6.45 17.5 2 12.04 2zm5.78 14.12c-.24.68-1.42 1.3-1.97 1.38-.52.08-1.18.11-1.91-.12-.44-.14-1.01-.33-1.74-.65-3.06-1.32-5.06-4.41-5.21-4.61-.15-.2-1.24-1.65-1.24-3.15s.78-2.24 1.06-2.54c.28-.3.6-.38.8-.38.2 0 .4 0 .58.01.18.01.43-.07.67.51.24.6.84 2.05.91 2.2.08.15.13.33.03.53-.1.2-.15.33-.3.5-.15.17-.31.39-.45.52-.15.15-.3.31-.13.6.17.3.78 1.29 1.67 2.09 1.15 1.02 2.12 1.34 2.42 1.49.3.15.48.13.65-.08.18-.2.75-.87.95-1.17.2-.3.4-.25.67-.15.27.1 1.72.81 2.02.96.3.15.5.22.57.34.08.13.08.73-.16 1.41z"
          />
        </svg>
      </a>
    }
  `,
  styles: `
    .floating-whatsapp-fab {
      position: fixed;
      right: 20px;
      bottom: 20px;
      z-index: 950;
      width: 54px;
      height: 54px;
      border-radius: 50%;
      background: #25d366;
      color: #ffffff;
      display: inline-flex;
      align-items: center;
      justify-content: center;
      box-shadow: 0 10px 26px rgba(15, 23, 42, 0.25);
      border: 2px solid #ffffff;
      text-decoration: none;
      transition:
        transform 0.16s ease,
        background-color 0.16s ease;
    }

    .floating-whatsapp-fab:hover {
      transform: translateY(-2px) scale(1.04);
      background: #1ebe5d;
    }

    @media (max-width: 640px) {
      .floating-whatsapp-fab {
        right: 14px;
        bottom: 14px;
        width: 48px;
        height: 48px;
      }
    }
  `,
})
export class FloatingWhatsapp {
  readonly phoneOverride = input<string | null>(null);

  protected readonly whatsappHref = computed<string | null>(() => {
    const source = this.phoneOverride() ?? environment.contact.whatsapp ?? '';
    const raw = source.replace(/\D/g, '');
    const digits = /^9\d{8}$/.test(raw) ? `51${raw}` : raw;
    if (!/^\d{9,15}$/.test(digits)) {
      return null;
    }
    const text = encodeURIComponent('Hola Canchero, necesito ayuda con una reserva.');
    return `https://wa.me/${digits}?text=${text}`;
  });
}
