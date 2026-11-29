import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';

export interface BeforeInstallPromptEvent extends Event {
  readonly platforms?: string[];
  prompt(): Promise<void>;
  readonly userChoice: Promise<{ outcome: 'accepted' | 'dismissed'; platform: string }>;
}

const DISMISS_STORAGE_KEY = 'canchero.pwa.dismissed_until';
const DISMISS_DAYS = 7;

@Injectable({ providedIn: 'root' })
export class PwaInstallService {
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);

  private deferredPrompt: BeforeInstallPromptEvent | null = null;

  readonly canPromptInstall = signal(false);
  readonly isStandalone = signal(false);
  readonly isIosSafari = signal(false);
  readonly dismissed = signal(false);

  readonly showBanner = computed(
    () =>
      !this.isStandalone() && !this.dismissed() && (this.canPromptInstall() || this.isIosSafari()),
  );

  constructor() {
    if (typeof window === 'undefined') return;

    this.isStandalone.set(this.detectStandalone());
    this.isIosSafari.set(this.detectIosSafari());
    this.dismissed.set(this.readDismissedState());

    const onBeforeInstall = (event: Event) => {
      event.preventDefault();
      this.deferredPrompt = event as BeforeInstallPromptEvent;
      this.canPromptInstall.set(true);
    };

    const onAppInstalled = () => {
      this.deferredPrompt = null;
      this.canPromptInstall.set(false);
      this.isStandalone.set(true);
    };

    window.addEventListener('beforeinstallprompt', onBeforeInstall);
    window.addEventListener('appinstalled', onAppInstalled);

    this.destroyRef.onDestroy(() => {
      window.removeEventListener('beforeinstallprompt', onBeforeInstall);
      window.removeEventListener('appinstalled', onAppInstalled);
    });

    this.registerServiceWorker();
  }

  async install(): Promise<'accepted' | 'dismissed' | 'unavailable'> {
    const promptEvent = this.deferredPrompt;
    if (!promptEvent) return 'unavailable';
    try {
      await promptEvent.prompt();
      const choice = await promptEvent.userChoice;
      this.deferredPrompt = null;
      this.canPromptInstall.set(false);
      if (choice.outcome === 'accepted') {
        this.isStandalone.set(true);
      }
      return choice.outcome;
    } catch {
      return 'unavailable';
    }
  }

  dismiss(): void {
    this.dismissed.set(true);
    this.deferredPrompt = null;
    this.canPromptInstall.set(false);
    try {
      const until = Date.now() + DISMISS_DAYS * 24 * 60 * 60 * 1000;
      window.localStorage?.setItem(DISMISS_STORAGE_KEY, String(until));
    } catch {
      // Sin almacenamiento persistente disponible
    }
  }

  private registerServiceWorker(): void {
    try {
      const nav = this.document.defaultView?.navigator;
      const ua = nav?.userAgent || '';
      if (!nav || !('serviceWorker' in nav) || ua.includes('jsdom')) {
        return;
      }
      void nav.serviceWorker.register('/sw.js').catch(() => undefined);
    } catch {
      // Registro opcional en navegadores compatibles
    }
  }

  private detectStandalone(): boolean {
    try {
      const win = this.document.defaultView;
      if (!win) return false;
      const matchMediaStandalone =
        typeof win.matchMedia === 'function' &&
        win.matchMedia('(display-mode: standalone)').matches;
      const iosStandalone = Boolean(
        (win.navigator as unknown as { standalone?: boolean }).standalone,
      );
      return matchMediaStandalone || iosStandalone;
    } catch {
      return false;
    }
  }

  private detectIosSafari(): boolean {
    try {
      const nav = this.document.defaultView?.navigator;
      if (!nav) return false;
      const ua = nav.userAgent || '';
      const isIos = /iphone|ipad|ipod/i.test(ua);
      const isSafari = /safari/i.test(ua) && !/crios|fxios|edgios|opios/i.test(ua);
      return isIos && isSafari && !this.detectStandalone();
    } catch {
      return false;
    }
  }

  private readDismissedState(): boolean {
    try {
      const raw = window.localStorage?.getItem(DISMISS_STORAGE_KEY);
      if (!raw) return false;
      const until = Number(raw);
      return Number.isFinite(until) && until > Date.now();
    } catch {
      return false;
    }
  }
}
