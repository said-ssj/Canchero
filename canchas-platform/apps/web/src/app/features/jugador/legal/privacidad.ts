import { Component, OnInit, inject, signal, computed } from '@angular/core';
import { CommonModule } from '@angular/common';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { environment } from '@env/environment';
import { TermsAdminService } from '@core/services/terms-admin.service';

@Component({
  selector: 'app-privacidad',
  imports: [CommonModule, RouterLink, MatIconModule],
  styleUrl: './legal.css',
  templateUrl: './privacidad.html',
})
export class PrivacyPage implements OnInit {
  private readonly termsAdminService = inject(TermsAdminService);
  private readonly sanitizer = inject(DomSanitizer);

  protected readonly business = environment.business;
  private readonly rawContent = signal<string | null>(null);
  protected readonly dynamicContent = computed<SafeHtml | null>(() => {
    const raw = this.rawContent();
    return raw ? this.sanitizer.bypassSecurityTrustHtml(raw) : null;
  });
  protected readonly version = signal<string>('28 de noviembre de 2026');

  ngOnInit(): void {
    this.termsAdminService.getDocument('privacidad').subscribe({
      next: (data) => {
        if (data && data.contenido && data.contenido.trim().length > 0) {
          this.rawContent.set(data.contenido);
        }
        if (data && data.version && data.version.trim().length > 0) {
          this.version.set(data.version);
        }
      },
      error: () => {
        // Fallback al HTML estático predeterminado
      },
    });
  }
}

export { PrivacyPage as Privacidad };
