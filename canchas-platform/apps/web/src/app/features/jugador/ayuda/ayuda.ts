import { DOCUMENT } from '@angular/common';
import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatChipsModule } from '@angular/material/chips';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatTooltipModule } from '@angular/material/tooltip';
import { AuthService } from '@core/auth/auth.service';
import { DatabaseService } from '@core/supabase/database.service';
import {
  FAQ_ITEMS,
  type FaqCategory,
  type FaqItem,
  SUPPORT_CONFIG,
  buildFaqJsonLd,
  buildSupportMailtoUrl,
  getSupportAvailability,
} from './help-data';

@Component({
  selector: 'app-help-center',
  imports: [
    FormsModule,
    RouterLink,
    MatButtonModule,
    MatChipsModule,
    MatExpansionModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatTooltipModule,
  ],
  templateUrl: './ayuda.html',
  styleUrl: './ayuda.css',
})
export class HelpCenterPage {
  private readonly auth = inject(AuthService);
  private readonly db = inject(DatabaseService);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly searchQuery = signal('');
  protected readonly selectedCategory = signal<FaqCategory>('todas');
  protected readonly supportEmail = SUPPORT_CONFIG.supportEmail;
  protected readonly isOwner = computed(() => this.auth.isOwner());
  protected readonly availability = signal(getSupportAvailability());
  protected readonly recentBookingCode = signal<string | undefined>(undefined);

  protected readonly categories: readonly { id: FaqCategory; label: string }[] = [
    { id: 'todas', label: 'Todas' },
    { id: 'reservas', label: 'Reservas y clima' },
    { id: 'pagos', label: 'Pagos y devoluciones' },
    { id: 'seguridad', label: 'Verificación y protección' },
    { id: 'sedes', label: 'Dueños de sede' },
  ];

  constructor() {
    this.injectFaqJsonLd();

    if (this.auth.isLoggedIn()) {
      this.db
        .fetchMyBookings()
        .then(
          (
            bookings: Array<{
              codigoPase?: string;
              id?: string | number;
              status?: string;
            }>,
          ) => {
            if (bookings && bookings.length > 0) {
              const active = bookings.find((b) => b.status === 'CONFIRMADO') || bookings[0];
              this.recentBookingCode.set(active.codigoPase || String(active.id));
            }
          },
        )
        .catch(() => undefined);
    }
  }

  protected readonly supportMailUrl = computed(() =>
    buildSupportMailtoUrl(this.recentBookingCode()),
  );

  protected readonly filteredFaqs = computed<FaqItem[]>(() => {
    const q = this.searchQuery().trim().toLowerCase();
    const cat = this.selectedCategory();

    return FAQ_ITEMS.filter((item) => {
      if (cat !== 'todas' && item.category !== cat) return false;
      if (!q) return true;
      return (
        item.question.toLowerCase().includes(q) ||
        item.answer.toLowerCase().includes(q) ||
        item.categoryLabel.toLowerCase().includes(q) ||
        item.keywords.some((k) => k.toLowerCase().includes(q))
      );
    });
  });

  private injectFaqJsonLd(): void {
    const head = this.document?.head;
    if (!head) return;
    const existing = head.querySelector('script[data-canchero-schema="faq"]');
    existing?.remove();

    const script = this.document.createElement('script');
    script.type = 'application/ld+json';
    script.setAttribute('data-canchero-schema', 'faq');
    script.textContent = buildFaqJsonLd(FAQ_ITEMS);
    head.appendChild(script);

    this.destroyRef.onDestroy(() => {
      script.remove();
    });
  }
}
export { HelpCenterPage as Ayuda };
