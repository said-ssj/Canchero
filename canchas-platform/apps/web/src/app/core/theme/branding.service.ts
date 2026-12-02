import { DOCUMENT } from '@angular/common';
import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom, timeout } from 'rxjs';
import { environment } from '@env/environment';

export type BrandFont = 'jakarta' | 'outfit' | 'sistema' | 'serif';

export interface PlatformTheme {
  colorPrimario: string;
  colorAcento: string;
  fuente: BrandFont;
  nombreMarca: string;
  sufijoMarca: string;
}

export const DEFAULT_THEME: PlatformTheme = {
  colorPrimario: '#27802d',
  colorAcento: '#f5821f',
  fuente: 'jakarta',
  nombreMarca: 'Canchero',
  sufijoMarca: '.MVP',
};

export const BRAND_FONTS: Record<BrandFont, { label: string; stack: string }> = {
  jakarta: {
    label: 'Plus Jakarta Sans (oficial)',
    stack: "'Plus Jakarta Sans', -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif",
  },
  outfit: {
    label: 'Outfit (geométrica)',
    stack: "'Outfit', -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif",
  },
  sistema: {
    label: 'Fuente del sistema',
    stack: "system-ui, -apple-system, 'Segoe UI', Roboto, sans-serif",
  },
  serif: { label: 'Serif clásica', stack: "Georgia, 'Times New Roman', serif" },
};

/** Variables de marca que se sobrescriben en :root (todas las pantallas las usan). */
const PRIMARY_VARS = [
  '--brand',
  '--primary',
  '--color-brand',
  '--color-brand-green',
  '--can-color-primary',
  '--can-color-brand-green',
];
const ACCENT_VARS = ['--orange', '--color-brand-orange', '--can-color-brand-orange'];

/** Apariencia global editable por el superadmin: colores de marca, tipografía y nombre. */
@Injectable({ providedIn: 'root' })
export class BrandingService {
  private readonly http = inject(HttpClient);
  private readonly document = inject(DOCUMENT);
  private readonly url = `${environment.apiUrl}/platform/theme`;

  readonly theme = signal<PlatformTheme>(DEFAULT_THEME);

  constructor() {
    void this.load();
  }

  async load(): Promise<void> {
    try {
      const saved = await firstValueFrom(
        this.http.get<PlatformTheme>(this.url).pipe(timeout(10000)),
      );
      this.apply({ ...DEFAULT_THEME, ...saved });
    } catch {
      /* Sin API la web sigue con su tema por defecto. */
    }
  }

  async save(theme: PlatformTheme): Promise<PlatformTheme> {
    const saved = await firstValueFrom(this.http.put<PlatformTheme>(this.url, theme));
    this.apply(saved);
    return saved;
  }

  /** Aplica un tema sin guardarlo (vista previa del editor). */
  apply(theme: PlatformTheme): void {
    this.theme.set(theme);
    const style = this.document.documentElement.style;
    const isDefault = (key: keyof PlatformTheme) => theme[key] === DEFAULT_THEME[key];
    for (const v of PRIMARY_VARS) {
      if (isDefault('colorPrimario')) style.removeProperty(v);
      else style.setProperty(v, theme.colorPrimario);
    }
    if (isDefault('colorPrimario')) {
      style.removeProperty('--color-brand-green-dark');
      style.removeProperty('--color-brand-green-light');
    } else {
      style.setProperty(
        '--color-brand-green-dark',
        `color-mix(in srgb, ${theme.colorPrimario} 80%, black)`,
      );
      style.setProperty(
        '--color-brand-green-light',
        `color-mix(in srgb, ${theme.colorPrimario} 10%, white)`,
      );
    }
    for (const v of ACCENT_VARS) {
      if (isDefault('colorAcento')) style.removeProperty(v);
      else style.setProperty(v, theme.colorAcento);
    }
    const font = BRAND_FONTS[theme.fuente] ?? BRAND_FONTS.jakarta;
    for (const v of ['--font-sans', '--font-heading', '--font']) {
      if (isDefault('fuente')) style.removeProperty(v);
      else style.setProperty(v, font.stack);
    }
  }
}

/** Contraste WCAG contra blanco (mismo cálculo que valida la API). */
export function contrastWithWhite(hex: string): number {
  const n = Number.parseInt(hex.replace('#', ''), 16);
  if (!/^#[0-9a-f]{6}$/i.test(hex) || Number.isNaN(n)) return 0;
  const ch = (c: number) => {
    const v = c / 255;
    return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
  };
  const l = 0.2126 * ch((n >> 16) & 255) + 0.7152 * ch((n >> 8) & 255) + 0.0722 * ch(n & 255);
  return 1.05 / (l + 0.05);
}
