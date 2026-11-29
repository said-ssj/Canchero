import { Component, input } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';

@Component({
  standalone: true,
  selector: 'app-payment-trust-bar',
  imports: [MatIconModule],
  template: `
    <div
      class="trust-bar"
      [class.is-compact]="compact()"
      role="region"
      aria-label="Seguridad y medios de pago"
    >
      <div class="trust-lock-row">
        <mat-icon aria-hidden="true">lock</mat-icon>
        <span>Pago protegido</span>
      </div>

      <ul class="payment-logos" aria-label="Medios de pago aceptados">
        <li class="logo-pill logo-visa" title="Visa">
          <svg viewBox="0 0 64 24" width="52" height="20" role="img" aria-label="Visa">
            <rect width="64" height="24" rx="6" fill="#1A1F71" />
            <text
              x="32"
              y="16"
              text-anchor="middle"
              fill="#ffffff"
              font-family="system-ui, sans-serif"
              font-size="11"
              font-weight="800"
              font-style="italic"
            >
              VISA
            </text>
          </svg>
        </li>
        <li class="logo-pill logo-mastercard" title="Mastercard">
          <svg viewBox="0 0 92 24" width="76" height="20" role="img" aria-label="Mastercard">
            <rect width="92" height="24" rx="6" fill="#1E293B" />
            <circle cx="17" cy="12" r="6" fill="#EB001B" />
            <circle cx="25" cy="12" r="6" fill="#F79E1B" fill-opacity="0.92" />
            <text
              x="59"
              y="15.5"
              text-anchor="middle"
              fill="#ffffff"
              font-family="system-ui, sans-serif"
              font-size="9"
              font-weight="700"
            >
              Mastercard
            </text>
          </svg>
        </li>
      </ul>

      @if (!compact()) {
        <p class="trust-footnote">
          Tarjetas procesadas por Mercado Pago. La reserva se confirma tras verificar su aprobación.
        </p>
      }
    </div>
  `,
  styles: `
    .trust-bar {
      margin-top: 14px;
      padding: 12px 14px;
      border-radius: 4px;
      border: 1px solid var(--line, #dfe3e8);
      background: var(--surface, #f8faf9);
      display: flex;
      flex-direction: column;
      gap: 10px;
    }

    .trust-bar.is-compact {
      margin-top: 12px;
      padding: 10px 12px;
      gap: 8px;
    }

    .trust-lock-row {
      display: inline-flex;
      align-items: center;
      gap: 6px;
      font-size: 13px;
      font-weight: 700;
      color: #058046;
    }

    .trust-lock-row mat-icon {
      font-size: 17px;
      width: 17px;
      height: 17px;
    }

    .payment-logos {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 8px;
    }

    .logo-pill {
      display: inline-flex;
      align-items: center;
      line-height: 0;
    }

    .trust-footnote {
      margin: 0;
      font-size: 12px;
      color: var(--muted, #64748b);
    }

    :host-context(.dark-theme) .trust-bar {
      background: #161f1a;
      border-color: #293830;
    }

    :host-context(.dark-theme) .trust-lock-row {
      color: #4ade80;
    }

    :host-context(.dark-theme) .trust-footnote {
      color: #b4c2bb;
    }
  `,
})
export class PaymentTrustBar {
  readonly compact = input<boolean>(false);
}
