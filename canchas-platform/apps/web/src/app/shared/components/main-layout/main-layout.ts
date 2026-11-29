import { Component, inject } from '@angular/core';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { toSignal } from '@angular/core/rxjs-interop';
import { filter, map } from 'rxjs';
import { FloatingWhatsapp } from '../floating-whatsapp/floating-whatsapp';
import { Navbar } from '../navbar/navbar';
import { PwaInstallBanner } from '../pwa-install-banner/pwa-install-banner';
import { Footer } from '../footer/footer';

@Component({
  imports: [RouterOutlet, Navbar, Footer, PwaInstallBanner, FloatingWhatsapp],
  selector: 'app-main-layout',
  styleUrl: './main-layout.css',
  templateUrl: './main-layout.html',
})
export class MainLayout {
  private readonly router = inject(Router);

  protected readonly isLoginPage = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => /^\/(login|registro)(?:[/?#]|$)/.test(e.urlAfterRedirects || e.url)),
    ),
    { initialValue: /^\/(login|registro)(?:[/?#]|$)/.test(this.router.url) },
  );

  protected readonly isProfileRoute = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => {
        const url = e.urlAfterRedirects || e.url;
        return url.startsWith('/perfil') || url.startsWith('/perfiles');
      }),
    ),
    {
      initialValue:
        this.router.url.startsWith('/perfil') || this.router.url.startsWith('/perfiles'),
    },
  );

  protected readonly isMessagesRoute = toSignal(
    this.router.events.pipe(
      filter((e): e is NavigationEnd => e instanceof NavigationEnd),
      map((e) => (e.urlAfterRedirects || e.url).startsWith('/mensajes')),
    ),
    { initialValue: this.router.url.startsWith('/mensajes') },
  );
}
