import { Component, input, output, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';

/** Shared identity frame; business and personal data remain in their own services. */
@Component({
  selector: 'app-profile-header',
  imports: [MatButtonModule],
  template: `
    <section class="profile-hero" aria-labelledby="profile-title">
      <div class="profile-cover">
        <div class="cover-bg" aria-hidden="true">
          @if (cover() && brokenCover() !== cover()) {
            <img [src]="cover()" alt="" (error)="brokenCover.set(cover())" />
          } @else {
            <span class="cover-circle"></span>
          }
        </div>
      </div>
      <div class="profile-identity">
        <div class="identity-top" [class.no-avatar]="!showAvatar()">
          @if (showAvatar()) {
            <div class="profile-avatar" [class.business-avatar]="isBusiness() && !personalAvatar()">
              @if (photo() && brokenPhoto() !== photo()) {
                <img
                  [src]="photo()"
                  [alt]="'Foto de ' + name()"
                  (error)="brokenPhoto.set(photo())"
                />
              } @else if (isBusiness() && !personalAvatar()) {
                <span class="material-symbols-outlined business-avatar-icon" aria-hidden="true"
                  >stadium</span
                >
              } @else {
                <span>{{ initials() || name().trim().slice(0, 1).toUpperCase() || 'C' }}</span>
              }
              @if (editableAvatar()) {
                <button
                  mat-button
                  type="button"
                  class="avatar-change"
                  (click)="avatarEdit.emit()"
                  aria-label="Cambiar foto de perfil"
                >
                  <span class="material-symbols-outlined" aria-hidden="true">photo_camera</span>
                  Cambiar
                </button>
              }
            </div>
          }
          <div class="profile-actions-bar">
            <ng-content select="[profileActions]" />
          </div>
        </div>
        <div class="name-row">
          <div class="name-row-main">
            <h1 id="profile-title">{{ name() }}</h1>
            <span class="role-badge" [class.badge-owner]="isBusiness()">{{ badge() }}</span>
            @if (verified()) {
              <span class="verified-badge">
                <span class="material-symbols-outlined verified-icon" aria-hidden="true"
                  >verified</span
                >
                Sede verificada
              </span>
            }
          </div>
          <div class="name-row-end">
            <ng-content select="[profileIdentityEnd]" />
          </div>
        </div>
        <div class="profile-meta"><ng-content select="[profileMeta]" /></div>
        @if (description()) {
          <p class="profile-intro">{{ description() }}</p>
        }
        <ng-content select="[profileNotice]" />
      </div>
      <ng-content select="[profileTabs]" />
    </section>
  `,
  styleUrl: './profile-header.css',
})
export class ProfileHeader {
  readonly personalAvatar = input(false);
  readonly editableAvatar = input(false);
  readonly avatarEdit = output<void>();
  readonly showAvatar = input(true);
  readonly name = input.required<string>();
  readonly badge = input('Jugador');
  readonly photo = input<string | null | undefined>(null);
  readonly cover = input<string | null | undefined>(null);
  readonly description = input('');
  readonly initials = input('');
  readonly isBusiness = input(false);
  readonly verified = input(false);
  protected readonly brokenPhoto = signal<string | null | undefined>(null);
  protected readonly brokenCover = signal<string | null | undefined>(null);
}
