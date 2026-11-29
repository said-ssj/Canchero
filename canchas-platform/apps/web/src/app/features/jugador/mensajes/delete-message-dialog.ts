import { Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';

export interface DeleteMessageDialogData {
  scope: 'everyone' | 'me';
  hasAttachments: boolean;
}

@Component({
  selector: 'app-chat-delete-message-dialog',
  imports: [MatDialogModule, MatButtonModule, MatIconModule],
  template: `
    <h2 mat-dialog-title class="delete-title">
      <mat-icon aria-hidden="true">{{
        data.scope === 'everyone' ? 'delete_forever' : 'delete_outline'
      }}</mat-icon>
      {{
        data.scope === 'everyone' ? '¿Eliminar mensaje para todos?' : '¿Eliminar mensaje para ti?'
      }}
    </h2>
    <mat-dialog-content>
      @if (data.scope === 'everyone') {
        <p>
          Se eliminará el contenido real del mensaje para ti y para el destinatario, y se mostrará
          el aviso <strong>«Mensaje eliminado»</strong>.
          @if (data.hasAttachments) {
            También se eliminarán sus archivos adjuntos del almacenamiento seguro.
          }
        </p>
      } @else {
        <p>
          El mensaje desaparecerá solo de tu historial en esta conversación. La otra persona seguirá
          conservándolo.
        </p>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button type="button" [mat-dialog-close]="false">Cancelar</button>
      <button mat-flat-button color="warn" type="button" [mat-dialog-close]="true">
        {{ data.scope === 'everyone' ? 'Eliminar para todos' : 'Eliminar para mí' }}
      </button>
    </mat-dialog-actions>
  `,
  styles: [
    `
      .delete-title {
        display: flex;
        align-items: center;
        gap: 8px;
      }
      mat-dialog-content p {
        margin: 4px 0 0;
        line-height: 1.5;
      }
    `,
  ],
})
export class ChatDeleteMessageDialog {
  protected readonly data = inject<DeleteMessageDialogData>(MAT_DIALOG_DATA);
}
