import { Component, computed, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatTooltipModule } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';
import { environment } from '@env/environment';

export interface FooterZoneLink {
  readonly label: string;
  readonly zona: string;
}

export interface FooterSocialLink {
  readonly id: 'instagram' | 'facebook' | 'tiktok';
  readonly label: string;
  readonly url: string;
}

@Component({
  imports: [RouterLink, MatButtonModule, MatIconModule, MatTooltipModule],
  selector: 'app-footer',
  styleUrl: './footer.css',
  templateUrl: './footer.html',
})
export class Footer {
  readonly contactOverride = input<typeof environment.contact | null>(null);

  protected readonly year = signal(new Date().getFullYear());
  protected readonly contact = computed(() => this.contactOverride() ?? environment.contact);

  protected readonly zoneLinks: readonly FooterZoneLink[] = [
    { label: 'Lima Centro', zona: 'lima-centro' },
    { label: 'Lima Norte', zona: 'lima-norte' },
    { label: 'Lima Sur', zona: 'lima-sur' },
    { label: 'Lima Este', zona: 'lima-este' },
    { label: 'Callao', zona: 'callao' },
  ];

  protected readonly whatsappUrl = computed<string | null>(() => {
    const raw = (this.contact().whatsapp || '').replace(/\D/g, '');
    const digits = /^9\d{8}$/.test(raw) ? `51${raw}` : raw;
    if (!/^\d{9,15}$/.test(digits)) return null;
    return `https://wa.me/${digits}?text=${encodeURIComponent('Hola Canchero, necesito ayuda')}`;
  });

  protected readonly whatsappDisplay = computed<string | null>(() => {
    const raw = (this.contact().whatsapp || '').replace(/\D/g, '');
    if (!/^\d{9,15}$/.test(raw)) return null;
    if (raw.startsWith('51') && raw.length === 11) {
      return `+51 ${raw.slice(2, 5)} ${raw.slice(5, 8)} ${raw.slice(8)}`;
    }
    return `+${raw}`;
  });

  protected readonly emailAddress = computed<string | null>(() => {
    const email = (this.contact().email || '').trim();
    return /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(email) ? email : null;
  });

  protected readonly socialLinks = computed<FooterSocialLink[]>(() => {
    const c = this.contact();
    const list: FooterSocialLink[] = [];
    if (c.instagram?.startsWith('https://')) {
      list.push({ id: 'instagram', label: 'Instagram', url: c.instagram });
    }
    if (c.facebook?.startsWith('https://')) {
      list.push({ id: 'facebook', label: 'Facebook', url: c.facebook });
    }
    if (c.tiktok?.startsWith('https://')) {
      list.push({ id: 'tiktok', label: 'TikTok', url: c.tiktok });
    }
    return list;
  });
  protected readonly business = signal(environment.business);
}
