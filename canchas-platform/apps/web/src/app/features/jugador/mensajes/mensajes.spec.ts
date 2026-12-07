import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { MatBottomSheet } from '@angular/material/bottom-sheet';
import { MatDialog } from '@angular/material/dialog';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter, ActivatedRoute, convertToParamMap } from '@angular/router';
import { of, Subject, throwError } from 'rxjs';
import { describe, expect, it, vi, afterEach } from 'vitest';
import { AuthService } from '@core/auth/auth.service';
import { ChatService, ChatMessage, Conversation } from '@core/services/chat.service';
import { SecureFileService, SecureUploadHandle } from '@core/services/secure-file.service';
import { ToastService } from '@core/services/toast.service';
import { RealtimeAuthService } from '@core/supabase/realtime-auth.service';
import { Mensajes } from './mensajes';

describe('Mensajería privada', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    Object.defineProperty(document, 'visibilityState', { configurable: true, value: 'visible' });
  });

  const conversation: Conversation = {
    id: 'conversation-one',
    peerId: 'peer',
    name: 'Nombre y Apellidos Completos',
    photo: null,
    lastMessage: null,
    updatedAt: '2026-11-11T20:00:00Z',
    unread: 0,
    blockedByMe: false,
    canSend: true,
  };
  const message: ChatMessage = {
    id: '9007199254740993',
    conversationId: conversation.id,
    authorId: 'peer',
    text: '<script>alert(1)</script>',
    createdAt: '2026-11-11T20:00:00Z',
    requestId: 'request-one',
    status: 'entregado',
  };
  async function setup(overrides?: { messages?: ChatMessage[]; width?: number }) {
    if (overrides?.width !== undefined) {
      Object.defineProperty(window, 'innerWidth', { configurable: true, value: overrides.width });
    }
    const api = {
      list: vi.fn(() => of([conversation])),
      open: vi.fn(() => of(conversation)),
      contacts: vi.fn(() => of([])),
      accept: vi.fn(() =>
        of({ ...conversation, following: true, incomingRequest: false, canSend: true }),
      ),
      messages: vi.fn(() => of({ items: overrides?.messages ?? [message], hasMore: false })),
      read: vi.fn(() => of(undefined)),
      send: vi.fn(() => of({ ...message, authorId: 'me', text: 'Hola' })),
      deleteMessage: vi.fn((_convId: string, id: string, scope: 'everyone' | 'me') =>
        of(
          scope === 'everyone'
            ? {
                scope,
                message: {
                  ...message,
                  id,
                  authorId: 'me',
                  text: '',
                  deletedForEveryone: true,
                  canDeleteForEveryone: false,
                  attachments: [],
                },
              }
            : { scope, messageId: id },
        ),
      ),
      messageInfo: vi.fn((_convId: string, id: string) =>
        of({
          id,
          status: 'visto' as const,
          sentAt: '2026-11-11T20:00:00Z',
          deliveredAt: '2026-11-11T20:00:05Z',
          seenAt: '2026-11-11T20:01:00Z',
          readReceiptsVisible: true,
          deletedForEveryone: false,
          attachmentCount: 1,
        }),
      ),
      getPreferences: vi.fn(() => of({ readReceiptsEnabled: true })),
      updatePreferences: vi.fn((readReceiptsEnabled: boolean) => of({ readReceiptsEnabled })),
      block: vi.fn(() => of(undefined)),
      report: vi.fn(() => of(undefined)),
    };
    const secureFiles = {
      uploadFile: vi.fn(),
      deleteFile: vi.fn(() => of(undefined)),
      getSignedUrl: vi.fn((fileId: string) =>
        of({
          fileId,
          url: `/api/files/${fileId}/content?token=sig`,
          expiresAt: '2026-11-25T20:02:00Z',
          ttlSeconds: 120,
          disposition: 'inline' as const,
          mimeType: 'image/png',
          extension: 'png',
        }),
      ),
      resolveContentUrl: vi.fn((u: string) => u),
    };
    const toast = { show: vi.fn() };
    const channel = {
      on: vi.fn().mockReturnThis(),
      subscribe: vi.fn().mockReturnThis(),
      unsubscribe: vi.fn(),
    };
    TestBed.configureTestingModule({
      imports: [Mensajes],
      providers: [
        provideRouter([]),
        provideNoopAnimations(),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { queryParamMap: convertToParamMap({}) } },
        },
        {
          provide: AuthService,
          useValue: { ready: Promise.resolve(), user: signal({ id: 'me' }) },
        },
        { provide: ChatService, useValue: api },
        { provide: SecureFileService, useValue: secureFiles },
        { provide: ToastService, useValue: toast },
        { provide: RealtimeAuthService, useValue: { privateChannel: vi.fn(() => channel) } },
      ],
    });
    const fixture = TestBed.createComponent(Mensajes);
    fixture.detectChanges();
    await fixture.whenStable();
    await vi.waitFor(() => expect(channel.subscribe).toHaveBeenCalledOnce());
    return {
      fixture,
      page: fixture.componentInstance as any,
      api,
      secureFiles,
      toast,
      channel,
      dialogs: (fixture.componentInstance as any).dialogs as MatDialog,
      bottomSheet: (fixture.componentInstance as any).bottomSheet as MatBottomSheet,
    };
  }
  it('escapes messages, preserves large IDs and marks only the displayed history as read', async () => {
    const { fixture, page, api } = await setup();
    await page.choose(conversation.id);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain(message.text);
    expect(fixture.nativeElement.querySelector('.bubble script')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain(conversation.name);
    expect(api.read).toHaveBeenCalledWith(conversation.id, message.id);
    expect(page.messages()[0].id).toBe('9007199254740993');
  });
  it('reuses the request ID after an uncertain send failure', async () => {
    const { page, api } = await setup();
    await page.choose(conversation.id);
    api.send.mockReturnValueOnce(throwError(() => ({ status: 0 })) as any);
    page.draft = 'Hola';
    await page.send();
    expect(page.draft).toBe('Hola');
    const first = api.send.mock.calls[0] as unknown[];
    await page.send();
    const second = api.send.mock.calls[1] as unknown[];
    expect(first[2]).toBe(second[2]);
    expect(page.draft).toBe('');
  });
  it('discards a late response after selecting another conversation', async () => {
    const { page, api } = await setup();
    const pending = new Subject<{ items: ChatMessage[]; hasMore: boolean }>();
    api.messages.mockReturnValueOnce(pending as any);
    const first = page.choose(conversation.id);
    await page.choose('conversation-two');
    pending.next({ items: [{ ...message, text: 'Respuesta vieja' }], hasMore: false });
    pending.complete();
    await first;
    expect(page.messages().some((m: ChatMessage) => m.text === 'Respuesta vieja')).toBe(false);
  });
  it('shows an error and preserves the composer when the server blocks sending', async () => {
    const { page, api } = await setup();
    await page.choose(conversation.id);
    api.send.mockReturnValueOnce(
      throwError(() => ({
        error: { message: 'Esta conversación no permite nuevos mensajes' },
      })) as any,
    );
    page.draft = 'Hola';
    await page.send();
    expect(page.actionError()).toContain('no permite');
    expect(page.draft).toBe('Hola');
  });
  it('removes subscriptions when leaving the page', async () => {
    const { fixture, channel } = await setup();
    fixture.destroy();
    expect(channel.unsubscribe).toHaveBeenCalledOnce();
  });
  it('accepts an incoming request in place and displays the following state', async () => {
    const { fixture, page, api } = await setup();
    page.conversations.set([
      { ...conversation, incomingRequest: true, canSend: false, handle: 'persona' },
    ]);
    await page.choose(conversation.id);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('El usuario @persona te envió un mensaje');
    await page.accept();
    fixture.detectChanges();
    expect(api.accept).toHaveBeenCalledWith(conversation.id);
    expect(page.selected()).toBe(conversation.id);
    expect(page.conversation().following).toBe(true);
    expect(fixture.nativeElement.textContent).toContain('Siguiendo');
  });
  it('does not send a second outgoing request and keeps blocked identities generic', async () => {
    const { fixture, page, api } = await setup();
    await page.choose(conversation.id);
    page.conversations.set([{ ...conversation, canSend: false, outgoingRequest: true }]);
    page.draft = 'Segundo mensaje';
    await page.send();
    expect(api.send).not.toHaveBeenCalled();
    page.conversations.set([
      {
        ...conversation,
        name: 'Usuario Canchero',
        photo: null,
        restrictedProfile: true,
        canSend: false,
      },
    ]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.chat-heading a.peer-name')).toBeNull();
    expect(fixture.nativeElement.textContent).toContain('motivos de privacidad');
  });

  it('adjunta archivos con SecureFileService mostrando estado Verificando archivo, permite cancelar y envía solo con adjunto', async () => {
    const { fixture, page, api, secureFiles } = await setup();
    await page.choose(conversation.id);
    fixture.detectChanges();

    const progressSig = signal(95);
    const statusSig = signal<any>('scanning');
    const errorSig = signal<string | null>(null);
    const resultSig = signal<any>(null);
    const cancelSpy = vi.fn(async () => {
      statusSig.set('cancelled');
    });
    const disposeSpy = vi.fn();

    const handle: SecureUploadHandle = {
      id: 'up-1',
      file: new File(['img'], 'cancha.png', { type: 'image/png' }),
      previewUrl: 'blob:preview-1',
      isImage: true,
      progress: progressSig,
      status: statusSig,
      error: errorSig,
      result: resultSig,
      cancel: cancelSpy,
      done: Promise.resolve(null),
      disposePreview: disposeSpy,
    };
    secureFiles.uploadFile.mockReturnValueOnce(handle);

    const fileInputEvent = {
      target: { files: [handle.file], value: 'fake' },
    } as unknown as Event;
    page.onFilesSelected(fileInputEvent);
    fixture.detectChanges();

    expect(secureFiles.uploadFile).toHaveBeenCalledWith(handle.file, {
      context: 'CHAT_MESSAGE',
      resourceId: conversation.id,
    });
    expect(fixture.nativeElement.textContent).toContain('Verificando archivo…');

    // Simular cancelación durante subida/escaneo
    await page.removePendingUpload(handle);
    expect(cancelSpy).toHaveBeenCalledOnce();
    expect(disposeSpy).toHaveBeenCalledOnce();
    expect(page.pendingUploads()).toHaveLength(0);

    // Simular archivo limpio listo y envío SIN texto
    const cleanStatus = signal<any>('clean');
    const cleanResult = signal<any>({ id: 'file-clean-1' });
    secureFiles.uploadFile.mockReturnValueOnce({
      ...handle,
      id: 'up-2',
      status: cleanStatus,
      result: cleanResult,
      progress: signal(100),
    });
    api.send.mockReturnValueOnce(
      of({
        id: '100',
        conversationId: conversation.id,
        authorId: 'me',
        text: '',
        createdAt: '2026-11-25T14:00:00Z',
        requestId: 'req-att',
        status: 'enviado',
        canDeleteForEveryone: true,
      }),
    );

    page.onFilesSelected({ target: { files: [handle.file], value: '' } } as unknown as Event);
    page.draft = '';
    await page.send();

    expect(api.send).toHaveBeenCalledWith(conversation.id, '', expect.any(String), [
      'file-clean-1',
    ]);
  });

  it('oculta Eliminar para todos cuando ya fue visto y permite confirmar borrado cuando corresponde', async () => {
    const unseenOwn: ChatMessage = {
      id: '50',
      conversationId: conversation.id,
      authorId: 'me',
      text: 'No visto aún',
      createdAt: '2026-11-25T14:00:00Z',
      requestId: 'r-50',
      status: 'entregado',
      canDeleteForEveryone: true,
    };
    const seenOwn: ChatMessage = {
      id: '51',
      conversationId: conversation.id,
      authorId: 'me',
      text: 'Ya visto',
      createdAt: '2026-11-25T14:01:00Z',
      requestId: 'r-51',
      status: 'visto',
      seenAt: '2026-11-25T14:01:30Z',
      canDeleteForEveryone: false,
    };
    const { fixture, page, api, toast, dialogs } = await setup({ messages: [unseenOwn, seenOwn] });
    await page.choose(conversation.id);
    fixture.detectChanges();

    expect(page.canShowDeleteForEveryone(unseenOwn)).toBe(true);
    expect(page.canShowDeleteForEveryone(seenOwn)).toBe(false);

    vi.spyOn(dialogs, 'open').mockReturnValue({ afterClosed: () => of(true) } as any);
    api.messages.mockReturnValueOnce(
      of({
        items: [
          { ...unseenOwn, text: '', deletedForEveryone: true, canDeleteForEveryone: false },
          seenOwn,
        ],
        hasMore: false,
      }),
    );
    await page.promptDeleteMessage(unseenOwn, 'everyone');
    fixture.detectChanges();

    expect(api.deleteMessage).toHaveBeenCalledWith(conversation.id, '50', 'everyone');
    expect(toast.show).toHaveBeenCalledWith('Mensaje eliminado para todos');
    expect(fixture.nativeElement.textContent).toContain('Mensaje eliminado');

    api.messages.mockReturnValueOnce(
      of({
        items: [{ ...unseenOwn, text: '', deletedForEveryone: true, canDeleteForEveryone: false }],
        hasMore: false,
      }),
    );
    await page.promptDeleteMessage(seenOwn, 'me');
    expect(api.deleteMessage).toHaveBeenCalledWith(conversation.id, '51', 'me');
    expect(toast.show).toHaveBeenCalledWith('Mensaje eliminado para ti');
  });

  it('abre Info del mensaje con MatDialog en escritorio y MatBottomSheet en móvil', async () => {
    const { page, dialogs, bottomSheet } = await setup({ width: 1200 });
    await page.choose(conversation.id);
    const dialogSpy = vi.spyOn(dialogs, 'open').mockReturnValue({ afterClosed: () => of() } as any);
    const sheetSpy = vi.spyOn(bottomSheet, 'open').mockReturnValue({} as any);

    await page.openMessageInfo(message);
    expect(dialogSpy).toHaveBeenCalledOnce();
    expect(sheetSpy).not.toHaveBeenCalled();

    Object.defineProperty(window, 'innerWidth', { configurable: true, value: 480 });
    await page.openMessageInfo(message);
    expect(sheetSpy).toHaveBeenCalledOnce();
  });

  it('registra visto solo cuando IntersectionObserver reporta visibilidad y la pestaña está activa', async () => {
    let observerCb: ((entries: IntersectionObserverEntry[]) => void) | undefined;
    class MockIntersectionObserver {
      constructor(cb: (entries: IntersectionObserverEntry[]) => void) {
        observerCb = cb;
      }
      observe() {}
      disconnect() {}
    }
    vi.stubGlobal('IntersectionObserver', MockIntersectionObserver);

    let visibility: DocumentVisibilityState = 'hidden';
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: () => visibility,
    });

    const { fixture, page, api } = await setup();
    await page.choose(conversation.id);
    fixture.detectChanges();
    await new Promise((r) => setTimeout(r, 0));

    // Pestaña oculta: no registra visto aunque intersecte
    (observerCb as ((entries: IntersectionObserverEntry[]) => void) | undefined)?.([
      {
        isIntersecting: true,
        target: { dataset: { incomingMessageId: message.id } },
      } as unknown as IntersectionObserverEntry,
    ]);
    expect(api.read).not.toHaveBeenCalled();

    // Pestaña visible e intersección activa -> sí registra leído
    visibility = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));
    await new Promise((r) => setTimeout(r, 0));
    expect(api.read).toHaveBeenCalledWith(conversation.id, message.id);
  });

  it('actualiza la preferencia recíproca de confirmaciones de lectura', async () => {
    const { page, api, toast } = await setup();
    await page.toggleReadReceipts(false);
    expect(api.updatePreferences).toHaveBeenCalledWith(false);
    expect(page.readReceiptsEnabled()).toBe(false);
    expect(toast.show).toHaveBeenCalled();
  });
  it('does not silently send only the text when an attachment failed and supports retry', async () => {
    const { fixture, page, api, secureFiles } = await setup();
    await page.choose(conversation.id);
    const handle: any = {
      id: 'failed-upload',
      file: new File(['png'], 'image.png', { type: 'image/png' }),
      isImage: true,
      previewUrl: null,
      status: signal('error'),
      error: signal('Antivirus no disponible'),
      result: signal(null),
      progress: signal(95),
      disposePreview: vi.fn(),
      cancel: vi.fn(),
      done: Promise.resolve(null),
    };
    page.pendingUploads.set([handle]);
    page.draft = 'Foto del partido';
    fixture.detectChanges();
    await page.send();
    expect(api.send).not.toHaveBeenCalled();
    expect(page.draft).toBe('Foto del partido');
    expect(page.actionError()).toContain('Reintenta');
    const replacement = { ...handle, id: 'retry', status: signal('uploading') };
    secureFiles.uploadFile.mockReturnValueOnce(replacement);
    page.retryPendingUpload(handle);
    expect(secureFiles.uploadFile).toHaveBeenCalledWith(handle.file, {
      context: 'CHAT_MESSAGE',
      resourceId: conversation.id,
    });
    expect(page.pendingUploads()[0]).toBe(replacement);
    expect(handle.disposePreview).toHaveBeenCalledOnce();
    fixture.destroy();
  });
});
