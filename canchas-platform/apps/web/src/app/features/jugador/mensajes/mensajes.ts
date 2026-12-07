import {
  Component,
  DestroyRef,
  ElementRef,
  OnInit,
  ViewChild,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { MatBottomSheet, MatBottomSheetModule } from '@angular/material/bottom-sheet';
import { MatButtonModule } from '@angular/material/button';
import { MAT_RIPPLE_GLOBAL_OPTIONS } from '@angular/material/core';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule } from '@angular/material/menu';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatTooltipModule } from '@angular/material/tooltip';
import { firstValueFrom } from 'rxjs';
import { AuthService } from '@core/auth/auth.service';
import {
  ChatAttachment,
  ChatMessage,
  ChatMessageInfo,
  ChatService,
  ChatContact,
  Conversation,
} from '@core/services/chat.service';
import {
  MAX_FILES_BY_CONTEXT,
  SecureFileService,
  SecureUploadHandle,
} from '@core/services/secure-file.service';
import { ToastService } from '@core/services/toast.service';
import { RealtimeAuthService } from '@core/supabase/realtime-auth.service';
import { EmojiButton } from '@shared/components/emoji-button/emoji-button';
import { ChatDeleteMessageDialog } from './delete-message-dialog';
import { ChatMessageInfoDialog, ChatMessageInfoSheet } from './message-info-sheet';
import { ChatReportDialog } from './report-dialog';

@Component({
  selector: 'app-mensajes',
  providers: [{ provide: MAT_RIPPLE_GLOBAL_OPTIONS, useValue: { disabled: true } }],
  imports: [
    CommonModule,
    FormsModule,
    RouterLink,
    MatBottomSheetModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatMenuModule,
    MatProgressBarModule,
    MatSlideToggleModule,
    MatTooltipModule,
    EmojiButton,
  ],
  templateUrl: './mensajes.html',
  styleUrl: './mensajes.css',
})
export class Mensajes implements OnInit {
  protected readonly auth = inject(AuthService);
  private readonly api = inject(ChatService);
  private readonly realtime = inject(RealtimeAuthService);
  private readonly secureFiles = inject(SecureFileService);
  private readonly toast = inject(ToastService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly dialogs = inject(MatDialog);
  private readonly bottomSheet = inject(MatBottomSheet);
  private readonly destroy = inject(DestroyRef);
  @ViewChild('history') private history?: ElementRef<HTMLElement>;

  protected readonly maxChatAttachments = MAX_FILES_BY_CONTEXT.CHAT_MESSAGE;
  protected readonly conversations = signal<Conversation[]>([]);
  protected readonly selected = signal<string | null>(null);
  protected readonly conversation = computed(() =>
    this.conversations().find((c) => c.id === this.selected()),
  );
  protected readonly messages = signal<ChatMessage[]>([]);
  protected readonly pendingUploads = signal<SecureUploadHandle[]>([]);
  protected readonly attachmentUrls = signal<Record<string, string>>({});
  protected readonly readReceiptsEnabled = signal(true);
  protected readonly savingPreferences = signal(false);

  protected readonly anyUploadBusy = computed(() =>
    this.pendingUploads().some((u) => ['validating', 'uploading', 'scanning'].includes(u.status())),
  );
  protected readonly anyUploadFailed = computed(() =>
    this.pendingUploads().some((u) => ['error', 'rejected', 'cancelled'].includes(u.status())),
  );
  protected readonly readyAttachmentIds = computed(() =>
    this.pendingUploads()
      .filter((u) => u.status() === 'clean')
      .map((u) => u.result()?.id)
      .filter((id): id is string => Boolean(id)),
  );

  protected readonly busy = signal(true);
  protected readonly sending = signal(false);
  protected readonly loadingOlder = signal(false);
  protected readonly hasMore = signal(false);
  protected readonly error = signal('');
  protected readonly actionError = signal('');
  protected readonly notice = signal('');
  protected readonly live = signal(false);
  protected readonly blocking = signal(false);
  protected draft = '';
  protected searchText = '';
  protected readonly contacts = signal<ChatContact[]>([]);
  protected readonly contactsLoading = signal(false);
  protected readonly contactsError = signal('');
  private contactRequest = 0;
  protected readonly visibleConversations = computed(() =>
    this.conversations().filter((c) =>
      `${c.name} ${c.handle || ''}`.toLowerCase().includes(this.searchTextSignal()),
    ),
  );
  private readonly searchTextSignal = signal('');
  private retry?: { id: string; text: string; attachmentIds: string[]; requestId: string };
  private generation = 0;
  private dead = false;
  private currentIdentity?: string;
  private reading = false;
  private lastReadSentByConv = new Map<string, string>();
  private intersectingIncomingIds = new Set<string>();
  private messageObserver?: IntersectionObserver;
  private listRequest?: Promise<void>;
  private messageRequest?: { id: string; generation: number; promise: Promise<void> };
  private poll?: ReturnType<typeof setInterval>;
  private refreshTimer?: ReturnType<typeof setTimeout>;
  private observeTimer?: ReturnType<typeof setTimeout>;
  private channel?: Awaited<ReturnType<RealtimeAuthService['privateChannel']>>;

  private readonly onVisibilityChange = () => {
    if (document.visibilityState === 'visible') {
      void this.flushVisibleIncomingRead();
    }
  };

  constructor() {
    if (typeof document !== 'undefined') {
      document.addEventListener('visibilitychange', this.onVisibilityChange);
    }

    effect(() => {
      const userId = this.auth.user()?.id;
      if (this.currentIdentity && this.currentIdentity !== userId) {
        this.dead = true;
        this.generation++;
        this.clearPendingUploads(true);
        this.disconnectObserver();
        this.messages.set([]);
        this.conversations.set([]);
        this.selected.set(null);
        this.draft = '';
        clearInterval(this.poll);
        clearTimeout(this.refreshTimer);
        clearTimeout(this.observeTimer);
        void this.channel?.unsubscribe();
        void this.router.navigate(['/login']);
      }
    });

    this.destroy.onDestroy(() => {
      this.dead = true;
      this.generation++;
      this.clearPendingUploads(true);
      this.disconnectObserver();
      if (typeof document !== 'undefined') {
        document.removeEventListener('visibilitychange', this.onVisibilityChange);
      }
      clearInterval(this.poll);
      clearTimeout(this.refreshTimer);
      clearTimeout(this.observeTimer);
      void this.channel?.unsubscribe();
    });
  }

  async ngOnInit() {
    await this.auth.ready;
    if (this.dead) return;
    if (!this.auth.user()) {
      await this.router.navigate(['/login'], { queryParams: { returnUrl: '/mensajes' } });
      return;
    }
    this.currentIdentity = this.auth.user()!.id;
    await Promise.all([this.refresh(), this.loadPreferences()]);
    await this.searchContacts();
    if (this.dead) return;
    const peer = this.route.snapshot.queryParamMap.get('usuario');
    if (peer) {
      try {
        const opened = await firstValueFrom(this.api.open(peer));
        if (this.dead) return;
        this.conversations.update((items) => [opened, ...items.filter((c) => c.id !== opened.id)]);
        await this.choose(opened.id);
        await this.router.navigate([], {
          relativeTo: this.route,
          queryParams: {},
          replaceUrl: true,
        });
      } catch (e) {
        this.error.set(this.reason(e, 'No se pudo abrir la conversación.'));
      }
    }
    void this.connect();
    this.poll = setInterval(() => {
      if (document.visibilityState === 'visible') void this.refresh();
    }, 30000);
  }

  private async loadPreferences(): Promise<void> {
    if (typeof this.api.getPreferences !== 'function') return;
    try {
      const prefs = await firstValueFrom(this.api.getPreferences());
      if (!this.dead) {
        this.readReceiptsEnabled.set(prefs.readReceiptsEnabled);
      }
    } catch {
      // Mantiene el valor predeterminado si el endpoint aún no está disponible
    }
  }

  protected async toggleReadReceipts(enabled: boolean): Promise<void> {
    if (typeof this.api.updatePreferences !== 'function' || this.savingPreferences()) return;
    const prev = this.readReceiptsEnabled();
    this.savingPreferences.set(true);
    this.readReceiptsEnabled.set(enabled);
    try {
      const saved = await firstValueFrom(this.api.updatePreferences(enabled));
      this.readReceiptsEnabled.set(saved.readReceiptsEnabled);
      this.toast.show(
        saved.readReceiptsEnabled
          ? 'Confirmaciones de lectura activadas'
          : 'Confirmaciones de lectura desactivadas (tampoco verás el visto de otros)',
      );
      await this.refresh();
    } catch (e) {
      this.readReceiptsEnabled.set(prev);
      this.actionError.set(this.reason(e, 'No se pudo actualizar tu privacidad de lectura.'));
    } finally {
      this.savingPreferences.set(false);
    }
  }

  private async connect() {
    try {
      const channel = await this.realtime.privateChannel(`chat-user:${this.auth.user()!.id}`);
      if (this.dead) {
        void channel.unsubscribe();
        return;
      }
      this.channel = channel;
      this.channel
        .on('broadcast', { event: 'changed' }, () => {
          clearTimeout(this.refreshTimer);
          this.refreshTimer = setTimeout(() => void this.refresh(), 150);
        })
        .subscribe((status) => {
          if (!this.dead) this.live.set(status === 'SUBSCRIBED');
        });
    } catch {
      if (!this.dead) this.live.set(false);
    }
  }

  protected async refresh() {
    if (this.listRequest) return this.listRequest;
    this.listRequest = this.reload();
    try {
      await this.listRequest;
    } finally {
      this.listRequest = undefined;
    }
  }

  private async reload() {
    try {
      const rows = await firstValueFrom(this.api.list());
      if (this.dead) return;
      this.conversations.set(rows);
      this.error.set('');
      if (this.selected()) await this.loadMessages(this.selected()!, false);
    } catch (e) {
      if (!this.dead) this.error.set(this.reason(e, 'No se pudieron cargar tus mensajes.'));
    } finally {
      if (!this.dead) this.busy.set(false);
    }
  }

  protected async choose(id: string) {
    this.generation++;
    this.clearPendingUploads(true);
    this.disconnectObserver();
    this.selected.set(id);
    this.messages.set([]);
    this.hasMore.set(false);
    this.draft = '';
    this.retry = undefined;
    this.actionError.set('');
    await this.loadMessages(id, true);
  }

  protected back() {
    this.generation++;
    this.clearPendingUploads(true);
    this.disconnectObserver();
    this.selected.set(null);
    this.messages.set([]);
  }

  private async loadMessages(id: string, bottom: boolean) {
    if (this.messageRequest?.id === id && this.messageRequest.generation === this.generation)
      return this.messageRequest.promise;
    const promise = this.fetchMessages(id, bottom);
    this.messageRequest = { id, generation: this.generation, promise };
    try {
      await promise;
    } finally {
      if (this.messageRequest?.promise === promise) this.messageRequest = undefined;
    }
  }

  private async fetchMessages(id: string, bottom: boolean) {
    const version = this.generation;
    const atBottom =
      bottom ||
      !this.history ||
      this.history.nativeElement.scrollHeight -
        this.history.nativeElement.scrollTop -
        this.history.nativeElement.clientHeight <
        70;
    try {
      // Reconsulta todo el historial visible cuando ya cargó para sincronizar estados (entregado/visto/eliminado)
      const page = await firstValueFrom(this.api.messages(id));
      if (this.dead || version !== this.generation || id !== this.selected()) return;

      const existing = this.messages().filter((m) => !m.id.startsWith('tmp-'));
      const olderPreserved = existing.filter(
        (old) => !page.items.some((fresh) => fresh.id === old.id),
      );
      const mergedMap = new Map<string, ChatMessage>();
      for (const m of olderPreserved) mergedMap.set(m.id, m);
      for (const m of page.items) mergedMap.set(m.id, m);
      const pendingTemp = this.messages().filter((m) => m.id.startsWith('tmp-'));

      const sorted = [
        ...[...mergedMap.values()].sort((a, b) => (BigInt(a.id) < BigInt(b.id) ? -1 : 1)),
        ...pendingTemp,
      ];
      this.messages.set(sorted);
      if (bottom) this.hasMore.set(page.hasMore);

      void this.prefetchImagePreviews(sorted);

      const last = page.items.at(-1);
      if (typeof IntersectionObserver !== 'undefined') {
        this.scheduleObserveIncoming(id);
      } else if (last && atBottom && document.visibilityState === 'visible') {
        await this.markReadUpTo(id, last.id);
      }

      if (atBottom) this.scrollBottom();
    } catch (e) {
      if (version === this.generation)
        this.actionError.set(this.reason(e, 'No se pudo cargar la conversación.'));
    }
  }

  protected async older() {
    const id = this.selected(),
      first = this.messages().find((m) => !m.id.startsWith('tmp-'));
    if (!id || !first || this.loadingOlder()) return;
    this.loadingOlder.set(true);
    const version = this.generation;
    try {
      const page = await firstValueFrom(this.api.messages(id, first.id));
      if (version !== this.generation || this.dead) return;
      this.messages.update((items) => [...page.items, ...items]);
      this.hasMore.set(page.hasMore);
      void this.prefetchImagePreviews(page.items);
      if (typeof IntersectionObserver !== 'undefined') {
        this.scheduleObserveIncoming(id);
      }
    } catch (e) {
      this.actionError.set(this.reason(e, 'No se pudieron cargar mensajes anteriores.'));
    } finally {
      this.loadingOlder.set(false);
    }
  }

  protected async historyScrolled() {
    if (typeof IntersectionObserver !== 'undefined') {
      await this.flushVisibleIncomingRead();
      return;
    }
    const id = this.selected(),
      last = [...this.messages()].reverse().find((m) => !m.id.startsWith('tmp-')),
      box = this.history?.nativeElement;
    if (
      !id ||
      !last ||
      !box ||
      this.reading ||
      !this.conversation()?.unread ||
      document.visibilityState !== 'visible' ||
      box.scrollHeight - box.scrollTop - box.clientHeight > 70
    )
      return;
    await this.markReadUpTo(id, last.id);
  }

  private disconnectObserver() {
    clearTimeout(this.observeTimer);
    this.messageObserver?.disconnect();
    this.messageObserver = undefined;
    this.intersectingIncomingIds.clear();
  }

  private scheduleObserveIncoming(conversationId: string) {
    clearTimeout(this.observeTimer);
    this.observeTimer = setTimeout(() => {
      if (this.dead || this.selected() !== conversationId || !this.history?.nativeElement) return;
      if (typeof IntersectionObserver === 'undefined') return;
      this.disconnectObserver();

      const rootEl = this.history.nativeElement;
      this.messageObserver = new IntersectionObserver(
        (entries) => {
          for (const entry of entries) {
            const msgId = (entry.target as HTMLElement).dataset['incomingMessageId'];
            if (!msgId) continue;
            if (entry.isIntersecting) {
              this.intersectingIncomingIds.add(msgId);
            } else {
              this.intersectingIncomingIds.delete(msgId);
            }
          }
          if (document.visibilityState === 'visible') {
            void this.flushVisibleIncomingRead();
          }
        },
        { root: rootEl, threshold: 0.5 },
      );

      const targets = rootEl.querySelectorAll<HTMLElement>('[data-incoming-message-id]');
      targets.forEach((el) => this.messageObserver?.observe(el));
    });
  }

  private async flushVisibleIncomingRead(): Promise<void> {
    const convId = this.selected();
    if (!convId || this.reading || document.visibilityState !== 'visible') return;
    if (this.intersectingIncomingIds.size === 0) return;

    let maxId: string | null = null;
    for (const id of this.intersectingIncomingIds) {
      if (maxId === null || BigInt(id) > BigInt(maxId)) {
        maxId = id;
      }
    }
    if (maxId) {
      await this.markReadUpTo(convId, maxId);
    }
  }

  private async markReadUpTo(conversationId: string, messageId: string): Promise<void> {
    if (this.reading) return;
    const alreadyMarked = this.lastReadSentByConv.get(conversationId);
    try {
      if (alreadyMarked && BigInt(alreadyMarked) >= BigInt(messageId)) {
        return;
      }
    } catch {
      if (alreadyMarked === messageId) return;
    }

    this.reading = true;
    try {
      await firstValueFrom(this.api.read(conversationId, messageId));
      this.lastReadSentByConv.set(conversationId, messageId);
      if (!this.dead) {
        this.conversations.update((items) =>
          items.map((c) => (c.id === conversationId ? { ...c, unread: 0 } : c)),
        );
      }
    } catch {
      /* Conserva el contador: el próximo refresco podrá reintentar. */
    } finally {
      this.reading = false;
    }
  }

  protected onFilesSelected(event: Event): void {
    const input = event.target as HTMLInputElement;
    const files = input.files ? Array.from(input.files) : [];
    input.value = '';
    if (files.length === 0) return;

    const convId = this.selected();
    if (!convId || !this.conversation()?.canSend) return;

    const current = this.pendingUploads();
    const remainingSlots = Math.max(0, this.maxChatAttachments - current.length);
    if (remainingSlots <= 0) {
      this.toast.show(`Puedes adjuntar hasta ${this.maxChatAttachments} archivos por mensaje.`);
      return;
    }

    const toProcess = files.slice(0, remainingSlots);
    if (files.length > remainingSlots) {
      this.toast.show(
        `Solo se agregaron ${remainingSlots} archivos (máximo ${this.maxChatAttachments} por mensaje).`,
      );
    }

    const added: SecureUploadHandle[] = [];
    for (const file of toProcess) {
      const handle = this.secureFiles.uploadFile(file, {
        context: 'CHAT_MESSAGE',
        resourceId: convId,
      });
      added.push(handle);
    }
    this.pendingUploads.update((prev) => [...prev, ...added]);
  }

  protected retryPendingUpload(handle: SecureUploadHandle): void {
    const id = this.selected();
    if (
      !id ||
      !this.conversation()?.canSend ||
      !['error', 'rejected', 'cancelled'].includes(handle.status())
    )
      return;
    const replacement = this.secureFiles.uploadFile(handle.file, {
      context: 'CHAT_MESSAGE',
      resourceId: id,
    });
    handle.disposePreview();
    this.pendingUploads.update((list) =>
      list.map((item) => (item.id === handle.id ? replacement : item)),
    );
    this.actionError.set('');
  }

  protected async removePendingUpload(handle: SecureUploadHandle): Promise<void> {
    const st = handle.status();
    if (st === 'validating' || st === 'uploading' || st === 'scanning') {
      await handle.cancel();
    } else if (st === 'clean' && handle.result()?.id) {
      try {
        await firstValueFrom(
          this.secureFiles.deleteFile(handle.result()!.id, 'Adjunto retirado antes de enviar'),
        );
      } catch {
        // Best effort
      }
    }
    handle.disposePreview();
    this.pendingUploads.update((list) => list.filter((u) => u.id !== handle.id));
  }

  private clearPendingUploads(disposePreviews: boolean): void {
    const list = this.pendingUploads();
    for (const u of list) {
      const st = u.status();
      if (st === 'validating' || st === 'uploading' || st === 'scanning') {
        void u.cancel();
      }
      if (disposePreviews) {
        u.disposePreview();
      }
    }
    this.pendingUploads.set([]);
  }

  protected uploadStateLabel(handle: SecureUploadHandle): string {
    switch (handle.status()) {
      case 'validating':
        return 'Validando archivo…';
      case 'uploading':
        return `Subiendo (${handle.progress()}%)…`;
      case 'scanning':
        return 'Verificando archivo…';
      case 'clean':
        return 'Listo para enviar';
      case 'rejected':
        return handle.error() || 'Archivo rechazado';
      case 'cancelled':
        return 'Subida cancelada';
      case 'error':
        return handle.error() || 'Error al subir';
    }
  }

  protected async send() {
    const id = this.selected(),
      text = this.draft.trim(),
      attachmentIds = this.readyAttachmentIds();
    if (this.anyUploadFailed()) {
      this.actionError.set('Reintenta o quita los archivos con error antes de enviar.');
      return;
    }
    if (
      !id ||
      (!text && attachmentIds.length === 0) ||
      this.sending() ||
      this.anyUploadBusy() ||
      !this.conversation()?.canSend
    )
      return;

    this.sending.set(true);
    this.actionError.set('');
    const sameRetry =
      this.retry &&
      this.retry.id === id &&
      this.retry.text === text &&
      JSON.stringify(this.retry.attachmentIds) === JSON.stringify(attachmentIds);
    if (!sameRetry) {
      this.retry = { id, text, attachmentIds, requestId: crypto.randomUUID() };
    }
    const attempt = this.retry!;
    const tempId = `tmp-${attempt.requestId}`;
    const optimistic: ChatMessage = {
      id: tempId,
      conversationId: id,
      authorId: this.auth.user()!.id,
      text,
      createdAt: new Date().toISOString(),
      requestId: attempt.requestId,
      status: 'sending',
      canDeleteForEveryone: false,
      attachments: [],
    };
    this.messages.update((items) => [...items, optimistic]);
    this.scrollBottom();

    try {
      const message = await firstValueFrom(
        attachmentIds.length > 0
          ? this.api.send(id, text, attempt.requestId, attachmentIds)
          : this.api.send(id, text, attempt.requestId),
      );
      if (this.dead || this.selected() !== id) return;
      this.messages.update((items) => {
        const withoutTemp = items.filter((m) => m.id !== tempId && m.id !== message.id);
        return [...withoutTemp, message];
      });
      if (this.draft.trim() === text) this.draft = '';
      this.retry = undefined;
      for (const u of this.pendingUploads()) {
        u.disposePreview();
      }
      this.pendingUploads.set([]);
      void this.prefetchImagePreviews([message]);
      this.scrollBottom();
      await this.refresh();
    } catch (e) {
      this.messages.update((items) => items.filter((m) => m.id !== tempId));
      if (this.selected() === id)
        this.actionError.set(this.reason(e, 'No se envió el mensaje. Puedes reintentar.'));
    } finally {
      this.sending.set(false);
    }
  }

  protected async promptDeleteMessage(m: ChatMessage, scope: 'everyone' | 'me'): Promise<void> {
    const convId = this.selected();
    if (!convId || m.id.startsWith('tmp-')) return;
    if (scope === 'everyone' && (!this.canShowDeleteForEveryone(m) || m.deletedForEveryone)) return;

    const confirmed = await firstValueFrom(
      this.dialogs
        .open(ChatDeleteMessageDialog, {
          width: '400px',
          maxWidth: '94vw',
          data: { scope, hasAttachments: (m.attachments?.length ?? 0) > 0 },
        })
        .afterClosed(),
    );
    if (!confirmed || typeof this.api.deleteMessage !== 'function') return;

    try {
      const resp = await firstValueFrom(this.api.deleteMessage(convId, m.id, scope));
      if (this.dead) return;
      if (scope === 'everyone') {
        this.messages.update((items) =>
          items.map((item) =>
            item.id === m.id
              ? (resp.message ?? {
                  ...item,
                  text: '',
                  deletedForEveryone: true,
                  canDeleteForEveryone: false,
                  attachments: [],
                })
              : item,
          ),
        );
        this.toast.show('Mensaje eliminado para todos');
      } else {
        this.messages.update((items) => items.filter((item) => item.id !== m.id));
        this.toast.show('Mensaje eliminado para ti');
      }
      await this.refresh();
    } catch (e) {
      const msg = this.reason(e, 'No se pudo eliminar el mensaje.');
      this.actionError.set(msg);
      this.toast.show(msg);
      await this.refresh();
    }
  }

  protected async openMessageInfo(m: ChatMessage): Promise<void> {
    const convId = this.selected();
    if (!convId || m.id.startsWith('tmp-')) return;

    let info: ChatMessageInfo;
    if (typeof this.api.messageInfo === 'function') {
      try {
        info = await firstValueFrom(this.api.messageInfo(convId, m.id));
      } catch (e) {
        this.actionError.set(this.reason(e, 'No se pudo obtener la información del mensaje.'));
        return;
      }
    } else {
      info = {
        id: m.id,
        status: m.status && m.status !== 'sending' ? m.status : 'enviado',
        sentAt: m.createdAt,
        deliveredAt: m.deliveredAt ?? m.createdAt,
        seenAt: m.seenAt ?? null,
        readReceiptsVisible: this.readReceiptsEnabled(),
        deletedForEveryone: Boolean(m.deletedForEveryone),
        attachmentCount: m.attachments?.length ?? 0,
      };
    }

    const isMobile = typeof window !== 'undefined' && window.innerWidth <= 650;
    if (isMobile) {
      this.bottomSheet.open(ChatMessageInfoSheet, { data: info });
    } else {
      this.dialogs.open(ChatMessageInfoDialog, {
        width: '380px',
        maxWidth: '94vw',
        data: info,
      });
    }
  }

  protected canShowDeleteForEveryone(m: ChatMessage): boolean {
    if (m.authorId !== this.auth.user()?.id || m.deletedForEveryone || m.id.startsWith('tmp-')) {
      return false;
    }
    return m.canDeleteForEveryone === true;
  }

  protected statusIcon(m: ChatMessage): string {
    switch (m.status) {
      case 'sending':
        return 'schedule';
      case 'entregado':
      case 'visto':
        return 'done_all';
      default:
        return 'done';
    }
  }

  protected statusLabel(m: ChatMessage): string {
    switch (m.status) {
      case 'sending':
        return 'Enviando';
      case 'visto':
        return 'Visto';
      case 'entregado':
        return 'Entregado';
      default:
        return 'Enviado';
    }
  }

  protected isImageAttachment(att: ChatAttachment): boolean {
    return (att.mimeType || '').startsWith('image/');
  }

  protected formatBytes(bytes: number): string {
    if (!bytes) return '0 KB';
    if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }

  protected async downloadAttachment(fileId: string): Promise<void> {
    try {
      const signed = await firstValueFrom(this.secureFiles.getSignedUrl(fileId, 'attachment'));
      const fullUrl = this.secureFiles.resolveContentUrl(signed.url);
      window.open(fullUrl, '_blank', 'noopener');
    } catch {
      this.toast.show('No se pudo obtener el enlace seguro de descarga.');
    }
  }

  private async prefetchImagePreviews(list: ChatMessage[]): Promise<void> {
    if (typeof this.secureFiles.getSignedUrl !== 'function') return;
    const current = this.attachmentUrls();
    for (const msg of list) {
      for (const att of msg.attachments ?? []) {
        if (!this.isImageAttachment(att) || current[att.id]) continue;
        try {
          const signed = await firstValueFrom(this.secureFiles.getSignedUrl(att.id, 'inline'));
          const resolved = this.secureFiles.resolveContentUrl(signed.url);
          if (!this.dead) {
            this.attachmentUrls.update((map) => ({ ...map, [att.id]: resolved }));
          }
        } catch {
          // Si falla la firma puntual, el usuario aún puede descargarlo manualmente
        }
      }
    }
  }

  protected async toggleBlock() {
    const conversation = this.conversation();
    if (!conversation || this.blocking()) return;
    this.blocking.set(true);
    try {
      await firstValueFrom(this.api.block(conversation.peerId, !conversation.blockedByMe));
      await this.refresh();
      await this.searchContacts();
    } catch (e) {
      this.actionError.set(this.reason(e, 'No se pudo actualizar el bloqueo.'));
    } finally {
      this.blocking.set(false);
    }
  }

  protected async report(block = true) {
    const id = this.selected();
    if (!id) return;
    if (block && !this.conversation()?.blockedByMe) {
      await this.toggleBlock();
      if (!this.conversation()?.blockedByMe) return;
    }
    const reason = await firstValueFrom(
      this.dialogs.open(ChatReportDialog, { width: '420px', maxWidth: '95vw' }).afterClosed(),
    );
    if (!reason) return;
    try {
      await firstValueFrom(this.api.report(id, reason.details, reason.category, block));
      this.notice.set('Reporte registrado. Una denuncia repetida no suma votos adicionales.');
    } catch (e) {
      this.actionError.set(this.reason(e, 'No se pudo guardar el reporte.'));
    }
  }

  protected async searchContacts() {
    const request = ++this.contactRequest;
    this.searchTextSignal.set(this.searchText.toLowerCase().trim().replace(/^@/, ''));
    this.contactsLoading.set(true);
    this.contactsError.set('');
    try {
      const contacts = await firstValueFrom(
        this.api.contacts(this.searchText.trim().replace(/^@/, '')),
      );
      if (!this.dead && request === this.contactRequest) this.contacts.set(contacts);
    } catch {
      if (!this.dead && request === this.contactRequest) {
        this.contacts.set([]);
        this.contactsError.set('No se pudieron cargar tus seguidos.');
      }
    } finally {
      if (!this.dead && request === this.contactRequest) this.contactsLoading.set(false);
    }
  }

  protected async openContact(contact: ChatContact) {
    this.error.set('');
    try {
      const c = await firstValueFrom(this.api.open(contact.id));
      if (this.dead) return;
      this.conversations.update((rows) => [c, ...rows.filter((r) => r.id !== c.id)]);
      await this.choose(c.id);
    } catch (e) {
      this.error.set(this.reason(e, 'No se pudo abrir la conversación.'));
    }
  }

  protected async accept() {
    const c = this.conversation();
    if (!c || this.blocking()) return;
    this.blocking.set(true);
    this.actionError.set('');
    try {
      const updated = await firstValueFrom(this.api.accept(c.id));
      if (this.dead) return;
      this.conversations.update((rows) => rows.map((r) => (r.id === updated.id ? updated : r)));
      this.notice.set('Ahora sigues a esta persona. Ya pueden conversar.');
    } catch (e) {
      this.actionError.set(this.reason(e, 'No se pudo aceptar la solicitud.'));
    } finally {
      this.blocking.set(false);
    }
  }

  private scrollBottom() {
    setTimeout(() => {
      if (!this.dead && this.history)
        this.history.nativeElement.scrollTop = this.history.nativeElement.scrollHeight;
    });
  }

  protected initials(name: string) {
    return name
      .split(/\s+/)
      .filter(Boolean)
      .slice(0, 2)
      .map((s) => s[0])
      .join('')
      .toUpperCase();
  }

  protected imageError(event: Event) {
    (event.target as HTMLImageElement).hidden = true;
  }

  private reason(e: unknown, fallback: string) {
    return (e as { error?: { message?: string } })?.error?.message || fallback;
  }
}
