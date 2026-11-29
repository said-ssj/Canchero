import { Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { PwaInstallService } from '@core/services/pwa-install.service';

@Component({
  standalone: true,
  selector: 'app-pwa-install-banner',
  imports: [MatButtonModule, MatIconModule],
  templateUrl: './pwa-install-banner.html',
  styleUrl: './pwa-install-banner.css',
})
export class PwaInstallBanner {
  protected readonly pwa = inject(PwaInstallService);

  protected async onInstall(): Promise<void> {
    await this.pwa.install();
  }

  protected onDismiss(): void {
    this.pwa.dismiss();
  }
}
