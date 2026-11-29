import { DOCUMENT } from '@angular/common';
import { Injectable, inject } from '@angular/core';
import { Meta, Title } from '@angular/platform-browser';

export interface SeoPageConfig {
  readonly title: string;
  readonly description: string;
  readonly canonicalPath?: string;
  readonly image?: string;
  readonly type?: 'website' | 'article';
  readonly noindex?: boolean;
}

const SITE_BASE_URL = 'https://canchero-iota.vercel.app';
const DEFAULT_IMAGE = `${SITE_BASE_URL}/images/IMAGEN_FUTBOL.webp`;

@Injectable({ providedIn: 'root' })
export class SeoService {
  private readonly titleService = inject(Title);
  private readonly meta = inject(Meta);
  private readonly document = inject(DOCUMENT);

  update(config: SeoPageConfig): void {
    const cleanTitle = (config.title || 'Canchero · Reserva tu cancha').trim();
    const cleanDesc = (
      config.description ||
      'Reserva canchas deportivas verificadas en Lima y Perú al instante con Canchero.'
    ).trim();
    const canonicalUrl = this.buildAbsoluteUrl(config.canonicalPath);
    const ogImage = this.buildImageUrl(config.image);
    const ogType = config.type || 'website';

    this.titleService.setTitle(cleanTitle);
    this.meta.updateTag({ name: 'description', content: cleanDesc });

    if (config.noindex) {
      this.meta.updateTag({ name: 'robots', content: 'noindex, nofollow' });
    } else {
      this.meta.removeTag("name='robots'");
    }

    this.meta.updateTag({ property: 'og:type', content: ogType });
    this.meta.updateTag({ property: 'og:site_name', content: 'Canchero' });
    this.meta.updateTag({ property: 'og:locale', content: 'es_PE' });
    this.meta.updateTag({ property: 'og:url', content: canonicalUrl });
    this.meta.updateTag({ property: 'og:title', content: cleanTitle });
    this.meta.updateTag({ property: 'og:description', content: cleanDesc });
    this.meta.updateTag({ property: 'og:image', content: ogImage });

    this.meta.updateTag({ name: 'twitter:card', content: 'summary_large_image' });
    this.meta.updateTag({ name: 'twitter:title', content: cleanTitle });
    this.meta.updateTag({ name: 'twitter:description', content: cleanDesc });
    this.meta.updateTag({ name: 'twitter:image', content: ogImage });

    this.setCanonicalLink(canonicalUrl);
  }

  setJsonLd(id: string, payload: Record<string, unknown>): void {
    const head = this.document?.head;
    if (!head) return;

    this.clearJsonLd(id);
    const script = this.document.createElement('script');
    script.type = 'application/ld+json';
    script.setAttribute('data-seo-jsonld', id);
    script.text = JSON.stringify(payload);
    head.appendChild(script);
  }

  clearJsonLd(id: string): void {
    const head = this.document?.head;
    if (!head) return;
    head.querySelector(`script[data-seo-jsonld="${id}"]`)?.remove();
  }

  private setCanonicalLink(url: string): void {
    const head = this.document?.head;
    if (!head) return;
    let link = head.querySelector<HTMLLinkElement>('link[rel="canonical"]');
    if (!link) {
      link = this.document.createElement('link');
      link.rel = 'canonical';
      head.appendChild(link);
    }
    link.href = url;
  }

  private buildAbsoluteUrl(path?: string): string {
    if (!path) return `${SITE_BASE_URL}/`;
    if (/^https?:\/\//i.test(path)) return path;
    const normalized = path.startsWith('/') ? path : `/${path}`;
    return `${SITE_BASE_URL}${normalized}`;
  }

  private buildImageUrl(image?: string): string {
    if (!image?.trim()) return DEFAULT_IMAGE;
    if (/^https?:\/\//i.test(image.trim())) return image.trim();
    const normalized = image.trim().startsWith('/') ? image.trim() : `/${image.trim()}`;
    return `${SITE_BASE_URL}${normalized}`;
  }
}
