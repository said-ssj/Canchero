import { Injectable, inject, signal } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';

@Injectable({
  providedIn: 'root',
})
export class ToastService {
  private readonly snackBar = inject(MatSnackBar);

  readonly message = signal('');
  readonly visible = signal(false);
  private timeout?: ReturnType<typeof setTimeout>;

  show(msg: string, durationMs = 3200): void {
    if (!msg) return;
    this.message.set(msg);
    this.visible.set(true);
    if (this.timeout) {
      clearTimeout(this.timeout);
    }
    this.snackBar.open(msg, 'Cerrar', {
      duration: durationMs,
      horizontalPosition: 'end',
      verticalPosition: 'bottom',
      panelClass: ['cn-snackbar'],
    });
    this.timeout = setTimeout(() => {
      this.visible.set(false);
    }, durationMs);
  }

  hide(): void {
    if (this.timeout) {
      clearTimeout(this.timeout);
    }
    this.visible.set(false);
    this.snackBar.dismiss();
  }
}
