import { Component, OnDestroy, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import {
  BRAND_FONTS,
  BrandFont,
  BrandingService,
  DEFAULT_THEME,
  PlatformTheme,
  contrastWithWhite,
} from '@core/theme/branding.service';

@Component({
  standalone: true,
  imports: [FormsModule],
  template: `
    <header>
      <div>
        <p class="eyebrow">PLATAFORMA</p>
        <h1>Apariencia</h1>
        <p>Colores de marca, tipografía y nombre que ven todas las pantallas de Canchero.</p>
      </div>
    </header>

    <div class="layout">
      <form class="card" (ngSubmit)="save()">
        <label>
          Color principal (botones, enlaces, sidebar activo)
          <span class="color-row">
            <input
              type="color"
              name="primarioPicker"
              [ngModel]="draft().colorPrimario"
              (ngModelChange)="patch({ colorPrimario: $event })"
              aria-label="Elegir color principal"
            />
            <input
              type="text"
              name="primario"
              maxlength="7"
              [ngModel]="draft().colorPrimario"
              (ngModelChange)="patch({ colorPrimario: $event })"
            />
          </span>
        </label>
        @if (lowContrast()) {
          <p class="warn" role="alert">
            Este color es muy claro: el texto blanco de los botones no se leería (contraste
            {{ contrast().toFixed(1) }}:1, mínimo 3:1). Elige un tono más oscuro.
          </p>
        }

        <label>
          Color de acento (insignias, detalles)
          <span class="color-row">
            <input
              type="color"
              name="acentoPicker"
              [ngModel]="draft().colorAcento"
              (ngModelChange)="patch({ colorAcento: $event })"
              aria-label="Elegir color de acento"
            />
            <input
              type="text"
              name="acento"
              maxlength="7"
              [ngModel]="draft().colorAcento"
              (ngModelChange)="patch({ colorAcento: $event })"
            />
          </span>
        </label>

        <label>
          Tipografía
          <select
            name="fuente"
            [ngModel]="draft().fuente"
            (ngModelChange)="patch({ fuente: $event })"
          >
            @for (f of fonts; track f.key) {
              <option [value]="f.key">{{ f.label }}</option>
            }
          </select>
        </label>

        <div class="two">
          <label>
            Nombre de la marca
            <input
              type="text"
              name="nombre"
              maxlength="40"
              required
              [ngModel]="draft().nombreMarca"
              (ngModelChange)="patch({ nombreMarca: $event })"
            />
          </label>
          <label>
            Sufijo
            <input
              type="text"
              name="sufijo"
              maxlength="20"
              [ngModel]="draft().sufijoMarca"
              (ngModelChange)="patch({ sufijoMarca: $event })"
            />
          </label>
        </div>

        @if (error()) {
          <p class="error" role="alert">{{ error() }}</p>
        }
        @if (message()) {
          <p class="ok" role="status">{{ message() }}</p>
        }

        <div class="actions">
          <button type="button" class="secondary" (click)="reset()" [disabled]="saving()">
            Restablecer diseño original
          </button>
          <button
            type="submit"
            [disabled]="saving() || lowContrast() || !draft().nombreMarca.trim()"
          >
            {{ saving() ? 'Guardando…' : 'Guardar y aplicar a toda la plataforma' }}
          </button>
        </div>
        <p class="note">
          Los cambios se ven al instante como vista previa; si sales sin guardar se descartan.
        </p>
      </form>

      <aside class="card preview" aria-label="Vista previa">
        <p class="eyebrow">VISTA PREVIA</p>
        <strong class="brand"
          >{{ draft().nombreMarca }}<span>{{ draft().sufijoMarca }}</span></strong
        >
        <h2>Reserva tu cancha en minutos</h2>
        <p>Así se verán los títulos y textos con la tipografía elegida.</p>
        <span class="badge">Destacada</span>
        <div class="actions">
          <button type="button">Reservar</button>
          <button type="button" class="secondary">Ver canchas</button>
        </div>
      </aside>
    </div>
  `,
  styles: [
    `
      :host {
        display: block;
        box-sizing: border-box;
        width: 100%;
        max-width: 1200px;
        margin: auto;
        padding: 28px;
        color: var(--color-ink-900);
        font-family: var(--font-sans);
      }
      .eyebrow {
        margin: 0;
        color: var(--primary);
        font-size: 12px;
        font-weight: 800;
        letter-spacing: 0.08em;
      }
      h1 {
        margin: 4px 0;
        font-family: var(--font-heading);
      }
      header p:not(.eyebrow) {
        color: var(--color-ink-500, #64748b);
      }
      .layout {
        display: grid;
        grid-template-columns: minmax(0, 1.4fr) minmax(280px, 1fr);
        gap: 20px;
        margin-top: 20px;
        align-items: start;
      }
      .card {
        display: grid;
        gap: 16px;
        padding: 22px;
        background: var(--color-surface, #fff);
        border: 1px solid var(--color-border, #dfe3e8);
        border-radius: 8px;
      }
      label {
        display: grid;
        gap: 6px;
        font-size: 13px;
        font-weight: 600;
      }
      input[type='text'],
      select {
        min-height: 40px;
        padding: 0 10px;
        border: 1px solid var(--color-border, #dfe3e8);
        border-radius: 6px;
        background: var(--color-surface, #fff);
        color: inherit;
        font: inherit;
        font-weight: 400;
      }
      .color-row {
        display: flex;
        gap: 10px;
        align-items: center;
      }
      input[type='color'] {
        width: 48px;
        height: 40px;
        padding: 2px;
        border: 1px solid var(--color-border, #dfe3e8);
        border-radius: 6px;
        background: none;
        cursor: pointer;
      }
      .color-row input[type='text'] {
        width: 110px;
        font-family: monospace;
      }
      .two {
        display: grid;
        grid-template-columns: 2fr 1fr;
        gap: 12px;
      }
      .actions {
        display: flex;
        flex-wrap: wrap;
        gap: 10px;
        justify-content: flex-end;
      }
      button {
        min-height: 40px;
        padding: 0 16px;
        border: 1px solid var(--primary);
        border-radius: 6px;
        background: var(--primary);
        color: #fff;
        font: inherit;
        font-weight: 700;
        cursor: pointer;
      }
      button.secondary {
        background: transparent;
        color: var(--primary);
      }
      button:disabled {
        opacity: 0.55;
        cursor: not-allowed;
      }
      .warn,
      .error {
        margin: 0;
        padding: 10px 12px;
        border-radius: 6px;
        background: var(--danger-bg, #fff3f3);
        color: var(--danger, #b91c1c);
        font-size: 13px;
      }
      .ok {
        margin: 0;
        color: var(--primary);
        font-weight: 600;
      }
      .note {
        margin: 0;
        color: var(--color-ink-500, #64748b);
        font-size: 12px;
      }
      .preview h2 {
        margin: 0;
        font-family: var(--font-heading);
      }
      .preview p {
        margin: 0;
        color: var(--color-ink-500, #64748b);
      }
      .brand {
        font-size: 22px;
        font-family: var(--font-heading);
      }
      .brand span {
        color: var(--orange);
      }
      .badge {
        justify-self: start;
        padding: 3px 10px;
        border-radius: 999px;
        background: var(--orange);
        color: #fff;
        font-size: 12px;
        font-weight: 700;
      }
      .preview .actions {
        justify-content: flex-start;
      }
      @media (max-width: 860px) {
        :host {
          padding: 16px;
        }
        .layout,
        .two {
          grid-template-columns: 1fr;
        }
      }
    `,
  ],
})
export class PlatformAppearance implements OnDestroy {
  private readonly branding = inject(BrandingService);
  /** Último tema guardado: se restaura si se sale sin guardar. */
  private saved = this.branding.theme();

  protected readonly fonts = (Object.keys(BRAND_FONTS) as BrandFont[]).map((key) => ({
    key,
    label: BRAND_FONTS[key].label,
  }));
  protected readonly draft = signal<PlatformTheme>({ ...this.saved });
  protected readonly contrast = computed(() => contrastWithWhite(this.draft().colorPrimario));
  protected readonly lowContrast = computed(() => this.contrast() < 3);
  protected readonly saving = signal(false);
  protected readonly error = signal('');
  protected readonly message = signal('');

  constructor() {
    // El tema pudo llegar de la API después de abrir la pantalla.
    void this.branding.load().then(() => {
      this.saved = this.branding.theme();
      this.draft.set({ ...this.saved });
    });
  }

  protected patch(change: Partial<PlatformTheme>): void {
    this.message.set('');
    this.error.set('');
    this.draft.update((d) => ({ ...d, ...change }));
    const next = this.draft();
    const validColors = [next.colorPrimario, next.colorAcento].every((c) =>
      /^#[0-9a-f]{6}$/i.test(c),
    );
    if (validColors) this.branding.apply(next);
  }

  protected reset(): void {
    this.patch({ ...DEFAULT_THEME });
  }

  protected async save(): Promise<void> {
    if (this.saving() || this.lowContrast()) return;
    this.saving.set(true);
    this.error.set('');
    try {
      this.saved = await this.branding.save(this.draft());
      this.draft.set({ ...this.saved });
      this.message.set('Apariencia guardada. Ya se ve en todas las pantallas.');
    } catch (e: any) {
      this.error.set(e?.error?.message || 'No se pudo guardar la apariencia.');
    } finally {
      this.saving.set(false);
    }
  }

  ngOnDestroy(): void {
    this.branding.apply(this.saved);
  }
}
