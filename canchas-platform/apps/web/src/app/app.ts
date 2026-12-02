import { Component, DestroyRef, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { SeoService, type SeoPageConfig } from '@core/services/seo.service';
import { filter } from 'rxjs/operators';
import { CommunityNotice } from './shared/components/community-notice/community-notice';

import { BrandingService } from '@core/theme/branding.service';
@Component({
  imports: [RouterOutlet, CommunityNotice],
  selector: 'app-root',
  styleUrl: './app.css',
  templateUrl: './app.html',
})
export class App {
  private readonly router = inject(Router);
  private readonly activatedRoute = inject(ActivatedRoute);
  private readonly seo = inject(SeoService);
  private readonly destroyRef = inject(DestroyRef);

  constructor() {
    // Carga y aplica la apariencia global (colores, tipografía, marca) definida por el superadmin.
    inject(BrandingService);
    this.router.events
      .pipe(
        filter((event): event is NavigationEnd => event instanceof NavigationEnd),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((event) => {
        if (typeof window !== 'undefined' && typeof window.scrollTo === 'function') {
          window.scrollTo({ top: 0, left: 0, behavior: 'instant' as ScrollBehavior });
        }

        let deepest: ActivatedRoute = this.activatedRoute;
        while (deepest.firstChild) {
          deepest = deepest.firstChild;
        }
        const routeSeo = deepest.snapshot?.data?.['seo'] as SeoPageConfig | undefined;
        const cleanPath = (event.urlAfterRedirects || event.url || '/').split('?')[0];
        if (routeSeo) {
          this.seo.update({
            ...routeSeo,
            canonicalPath: routeSeo.canonicalPath ?? cleanPath,
          });
        }
      });
  }
}
