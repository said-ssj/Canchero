import { Component, computed, inject, signal } from '@angular/core';
import { ThemeToggle } from '@shared/components/theme-toggle/theme-toggle';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink, ActivatedRoute } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatCardModule } from '@angular/material/card';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { AuthService } from '@core/auth/auth.service';
import type { UserRole } from '@shared/models/user.model';

@Component({
  imports: [
    FormsModule,
    ThemeToggle,
    RouterLink,
    MatButtonModule,
    MatButtonToggleModule,
    MatCardModule,
    MatCheckboxModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
  ],
  selector: 'app-registro',
  styleUrls: ['../login/login.css', './registro.css'],
  templateUrl: './registro.html',
})
export class Registro {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  protected readonly rol = signal<'jugador' | 'dueno'>('jugador');
  protected readonly rolQuery = inject(ActivatedRoute);

  constructor() {
    const rol = this.rolQuery.snapshot.queryParamMap.get('rol');
    if (rol === 'dueno') {
      this.rol.set('dueno');
    }
  }

  protected readonly nombre = signal('');
  protected readonly email = signal('');
  protected readonly telefono = signal('');
  protected readonly sede = signal('');
  protected readonly password = signal('');
  protected readonly passwordConfirm = signal('');
  protected readonly terminos = signal(false);
  protected readonly privacidadLeida = signal(false);

  protected readonly showPass = signal(false);
  protected readonly showPassConfirm = signal(false);

  protected readonly feedbackVisible = signal(false);
  protected readonly feedbackText = signal('Revisa los campos obligatorios.');
  protected readonly submitting = signal(false);
  protected readonly success = signal(false);
  protected readonly ownerPending = signal(false);

  protected readonly passMatch = computed(
    () => !!this.password() && this.password() === this.passwordConfirm(),
  );

  protected readonly roleText = computed(() =>
    this.rol() === 'jugador'
      ? 'Reserva turnos al instante, divide pagos y únete a convocatorias.'
      : 'Registra tu complejo. Un administrador validará tu cuenta antes de habilitar el panel.',
  );

  protected selectRol(rol: 'jugador' | 'dueno'): void {
    this.rol.set(rol);
  }

  protected onSubmit(): void {
    const nombre = this.nombre().trim();
    const email = this.email().trim();
    const telefono = this.telefono().trim();
    const pass = this.password();
    const confirm = this.passwordConfirm();

    if (!nombre || !email) {
      this.feedbackText.set('Por favor completa todos los campos requeridos.');
      this.feedbackVisible.set(true);
      return;
    }

    if (this.rol() === 'dueno' && !this.sede().trim()) {
      this.feedbackText.set('Por favor ingresa el nombre de tu sede o complejo.');
      this.feedbackVisible.set(true);
      return;
    }

    if (!this.terminos() || !this.privacidadLeida()) {
      this.feedbackText.set(
        'Debes aceptar los Términos y confirmar que leíste la Política de Privacidad.',
      );
      this.feedbackVisible.set(true);
      return;
    }

    if (pass.length < 8) {
      this.feedbackText.set('La contraseña debe contener al menos 8 caracteres.');
      this.feedbackVisible.set(true);
      return;
    }

    if (pass !== confirm) {
      this.feedbackText.set('Las contraseñas no coinciden. Verifícalas.');
      this.feedbackVisible.set(true);
      return;
    }

    this.feedbackVisible.set(false);
    this.submitting.set(true);

    const userRole: UserRole = this.rol() === 'dueno' ? 'OWNER' : 'PLAYER';
    const ownerRegistration = this.rol() === 'dueno';
    this.auth
      .register({
        nombre,
        email,
        telefono,
        rol: userRole,
        password: pass,
        sedeSolicitada: this.sede(),
        termsAccepted: this.terminos(),
        privacyNoticeAcknowledged: this.privacidadLeida(),
      })
      .subscribe((user) => {
        if (!user) {
          this.submitting.set(false);
          this.feedbackText.set('No se pudo crear la cuenta. Inténtalo nuevamente.');
          this.feedbackVisible.set(true);
          this.success.set(false);
          return;
        }
        this.submitting.set(false);
        this.success.set(true);
        this.ownerPending.set(ownerRegistration && !this.auth.isOwner());
        void this.router.navigate(['/perfil'], {
          queryParams: {
            acceso: 'registro',
            regreso: ownerRegistration ? '/registrar-sede' : '/itinerario',
          },
          replaceUrl: true,
        });
      });
  }
}
