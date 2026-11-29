import { DatePipe } from '@angular/common';
import { Component, EventEmitter, Input, Output, inject } from '@angular/core';
import { MAT_BOTTOM_SHEET_DATA, MatBottomSheetRef } from '@angular/material/bottom-sheet';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import type { ChatMessageInfo } from '@core/services/chat.service';

@Component({
  selector: 'app-chat-message-info-panel',
  imports: [DatePipe, MatButtonModule, MatIconModule],
  template: `
    <div class="info-panel">
      <header class="info-header">
        <div class="info-title-row">
          <mat-icon aria-hidden="true">info</mat-icon>
          <h2>Info del mensaje</h2>
        </div>
        <button mat-icon-button type="button" (click)="close.emit()" aria-label="Cerrar">
          <mat-icon>close</mat-icon>
        </button>
      </header>

      <dl class="info-list">
        <div class="info-row">
          <dt>Estado</dt>
          <dd>
            <span class="status-pill" [class.is-seen]="info.status === 'visto'">
              <mat-icon aria-hidden="true">
                {{ info.status === 'enviado' ? 'done' : 'done_all' }}
              </mat-icon>
              {{
                info.status === 'visto'
                  ? 'Visto'
                  : info.status === 'entregado'
                    ? 'Entregado'
                    : 'Enviado'
              }}
            </span>
          </dd>
        </div>

        <div class="info-row">
          <dt>Enviado</dt>
          <dd>{{ info.sentAt | date: 'dd MMM yyyy, HH:mm:ss' }}</dd>
        </div>

        <div class="info-row">
          <dt>Entregado</dt>
          <dd>
            @if (info.deliveredAt) {
              {{ info.deliveredAt | date: 'dd MMM yyyy, HH:mm:ss' }}
            } @else {
              Pendiente de entrega
            }
          </dd>
        </div>

        <div class="info-row">
          <dt>Visto</dt>
          <dd>
            @if (!info.readReceiptsVisible) {
              Oculto por privacidad recíproca
            } @else if (info.seenAt) {
              {{ info.seenAt | date: 'dd MMM yyyy, HH:mm:ss' }}
            } @else {
              Aún no visto
            }
          </dd>
        </div>

        @if (info.attachmentCount > 0) {
          <div class="info-row">
            <dt>Adjuntos</dt>
            <dd>
              {{ info.attachmentCount }}
              {{ info.attachmentCount === 1 ? 'archivo' : 'archivos' }}
            </dd>
          </div>
        }
      </dl>

      @if (info.deletedForEveryone) {
        <p class="deleted-note">Este mensaje fue eliminado para todos.</p>
      }
    </div>
  `,
  styles: [
    `
      .info-panel {
        display: grid;
        gap: 14px;
        min-width: 260px;
      }
      .info-header {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 8px;
      }
      .info-title-row {
        display: flex;
        align-items: center;
        gap: 8px;
      }
      .info-title-row h2 {
        margin: 0;
        font-size: 1.08rem;
        font-weight: 700;
      }
      .info-list {
        margin: 0;
        display: grid;
        gap: 10px;
      }
      .info-row {
        display: flex;
        justify-content: space-between;
        align-items: center;
        gap: 12px;
        padding-bottom: 8px;
        border-bottom: 1px solid var(--color-border, #dfe3e8);
      }
      .info-row dt {
        color: var(--color-ink-600, #475569);
        font-size: 0.9rem;
      }
      .info-row dd {
        margin: 0;
        font-weight: 600;
        font-size: 0.9rem;
        text-align: right;
      }
      .status-pill {
        display: inline-flex;
        align-items: center;
        gap: 4px;
      }
      .status-pill mat-icon {
        font-size: 16px;
        width: 16px;
        height: 16px;
      }
      .status-pill.is-seen {
        color: var(--color-brand-green, #27802d);
      }
      .deleted-note {
        margin: 0;
        font-style: italic;
        font-size: 0.85rem;
        color: var(--color-ink-600, #475569);
      }
    `,
  ],
})
export class ChatMessageInfoPanel {
  @Input({ required: true }) info!: ChatMessageInfo;
  @Output() close = new EventEmitter<void>();
}

@Component({
  selector: 'app-chat-message-info-dialog',
  imports: [MatDialogModule, ChatMessageInfoPanel],
  template: `
    <div style="padding: 18px 20px">
      <app-chat-message-info-panel [info]="data" (close)="dialogRef.close()" />
    </div>
  `,
})
export class ChatMessageInfoDialog {
  protected readonly data = inject<ChatMessageInfo>(MAT_DIALOG_DATA);
  protected readonly dialogRef = inject(MatDialogRef<ChatMessageInfoDialog>);
}

@Component({
  selector: 'app-chat-message-info-sheet',
  imports: [ChatMessageInfoPanel],
  template: `
    <div style="padding: 8px 4px 12px">
      <app-chat-message-info-panel [info]="data" (close)="sheetRef.dismiss()" />
    </div>
  `,
})
export class ChatMessageInfoSheet {
  protected readonly data = inject<ChatMessageInfo>(MAT_BOTTOM_SHEET_DATA);
  protected readonly sheetRef = inject(MatBottomSheetRef<ChatMessageInfoSheet>);
}
