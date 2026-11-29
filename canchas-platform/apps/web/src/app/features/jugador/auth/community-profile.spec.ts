import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';
import { CommunityProfilePage } from './community-profile';
import {
  CommunityProfileService,
  CommunityProfile,
  CommunityPost,
} from '@core/services/community-profile.service';
import { AuthService } from '@core/auth/auth.service';
import { DatabaseService } from '@core/supabase/database.service';
import { ChatService } from '@core/services/chat.service';
import {
  SecureFileService,
  type SecureFileMetadata,
  type SecureUploadHandle,
} from '@core/services/secure-file.service';

// Estas pruebas usan servicios simulados; no deben abrir sockets hacia Supabase real.
vi.mock('@core/supabase/client', () => ({
  supabase: {
    getChannels: () => [],
    removeChannel: () => Promise.resolve(),
    channel: () => {
      const channel = { on: () => channel, subscribe: () => channel };
      return channel;
    },
  },
}));

describe('Perfil personal de dueño con varias sedes', () => {
  const data: CommunityProfile = {
    id: 'owner-a',
    name: 'Persona Apellido',
    photo: 'https://example.test/owner.jpg',
    role: 'Dueño',
    biography: 'Mi biografía',
    whatsapp: '',
    cover: null,
    followers: 0,
    following: 0,
    postCount: 0,
    venues: [
      { id: '10', name: 'Complejo Uno', photo: 'https://example.test/venue.jpg' },
      { id: '20', name: 'Complejo Dos' },
    ],
    reviewCount: 4,
    rating: 4,
    reviews: [],
  };
  async function setup(initialPosts: CommunityPost[] = [], viewerId = 'owner-a') {
    let seq = 0;
    const secureFiles = {
      validateClientFile: vi.fn((file: File) => {
        const ext = file.name.split('.').pop()?.toLowerCase() || '';
        if (ext === 'exe' || ext === 'svg') {
          return {
            valid: false,
            isImage: false,
            extension: ext,
            error: `Por seguridad, los archivos .${ext} están bloqueados.`,
          };
        }
        return {
          valid: true,
          isImage: ext === 'jpg' || ext === 'png' || ext === 'webp',
          extension: ext,
        };
      }),
      createPreviewUrl: vi.fn((file: File) => `blob:${file.name}`),
      revokePreviewUrl: vi.fn(),
      resolveContentUrl: vi.fn((url: string) =>
        url.startsWith('/') ? `http://localhost:8080${url}` : url,
      ),
      deleteFile: vi.fn(() => of(undefined)),
      uploadFile: vi.fn((file: File) => {
        seq += 1;
        const id = `00000000-0000-0000-0000-00000000000${seq}`;
        const ext = file.name.split('.').pop()?.toLowerCase() || 'png';
        const isImg = ext === 'png' || ext === 'jpg' || ext === 'webp';
        const meta: SecureFileMetadata = {
          id,
          context: 'COMMUNITY_POST',
          resourceId: null,
          subType: null,
          estado: 'limpio',
          mimeType: isImg ? 'image/png' : 'application/pdf',
          extension: ext,
          sizeBytes: file.size,
          sha256: 'abc',
          widthPx: isImg ? 1200 : null,
          heightPx: isImg ? 800 : null,
          gpsLatitude: null,
          gpsLongitude: null,
          gpsCapturedAt: null,
          antivirusStatus: 'limpio',
          antivirusEngine: 'test',
          sensitive: false,
          retentionUntil: null,
          createdAt: '2026-11-25T15:00:00Z',
        };
        const handle: SecureUploadHandle = {
          id: `draft-${seq}`,
          file,
          previewUrl: isImg ? `blob:${file.name}` : null,
          isImage: isImg,
          progress: signal(100),
          status: signal('clean'),
          error: signal<string | null>(null),
          result: signal<SecureFileMetadata | null>(meta),
          cancel: vi.fn(async () => {}),
          done: Promise.resolve(meta),
          disposePreview: vi.fn(),
        };
        return handle;
      }),
    };
    const api = {
      profile: vi.fn(() => of(data)),
      posts: vi.fn(() => of({ items: initialPosts, hasMore: false })),
      publish: vi.fn(),
      updatePost: vi.fn(),
      removePost: vi.fn(() => of(undefined)),
      relationship: vi.fn(() => of({ following: false })),
      follow: vi.fn(() => of(undefined)),
    };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [CommunityProfilePage],
      providers: [
        provideRouter([]),
        { provide: CommunityProfileService, useValue: api },
        { provide: SecureFileService, useValue: secureFiles },
        {
          provide: ChatService,
          useValue: { relationship: () => of({ blockedByMe: false }), block: () => of(undefined) },
        },
        {
          provide: AuthService,
          useValue: {
            user: signal({ id: viewerId }),
            isLoggedIn: signal(true),
            playerProfile: signal(null),
          },
        },
        {
          provide: DatabaseService,
          useValue: {
            catalogLoading: signal(false),
            catalogError: signal(false),
            getVenueDetalle: () => ({ canchas: [] }),
            getSedesPorDueno: () => [],
            sedes: signal([]),
            getReservasPorJugador: () => [],
          },
        },
      ],
    });
    const f = TestBed.createComponent(CommunityProfilePage);
    f.componentRef.setInput('userId', 'owner-a');
    f.detectChanges();
    await f.whenStable();
    await Promise.resolve();
    await Promise.resolve();
    f.detectChanges();
    return {
      f,
      api,
      secureFiles,
      c: f.componentInstance,
      element: f.nativeElement as HTMLElement,
    };
  }
  it('usa nombre y foto de la persona, nunca la fotografía de una sede como avatar', async () => {
    const { element } = await setup();
    expect(element.querySelector('h1')?.textContent).toContain('Persona Apellido');
    expect(element.querySelector('.profile-avatar img')?.getAttribute('src')).toBe(
      'https://example.test/owner.jpg',
    );
    expect(element.querySelector('.profile-avatar img')?.getAttribute('src')).not.toContain(
      'venue.jpg',
    );
    expect(element.textContent).toContain('2 sedes');
  });
  it('reúne todas las sedes en el mismo perfil y muestra el promedio general', async () => {
    const { f, c, element } = await setup();
    c['tab'].set('sedes');
    f.detectChanges();
    expect(element.textContent).toContain('Complejo Uno');
    expect(element.textContent).toContain('Complejo Dos');
    expect(element.textContent).toContain('4 opiniones');
    expect(
      [...element.querySelectorAll('.venue-card a')].map((a) => a.getAttribute('href')),
    ).toEqual(['/sedes/10', '/sedes/20']);
  });
  it('conserva texto y fotos ante un fallo al publicar y no anuncia una publicación guardada', async () => {
    const { c, api } = await setup();
    c['text'] = 'Una publicación pendiente';
    c['draftPhotos'].set(['data:image/jpeg;base64,pendiente']);
    api.publish.mockReturnValue(throwError(() => ({ status: 503 })));
    await c['publish']();
    expect(c['text']).toBe('Una publicación pendiente');
    expect(c['draftPhotos']()).toHaveLength(1);
    expect(c['posts']()).toHaveLength(0);
    expect(c['profile']()?.postCount).toBe(0);
    expect(c['actionError']()).toContain('No se publicó');
  });
  it('cambia vista propia y visitante sin cambiar el rol ni perder la opción de volver', async () => {
    const { f, c, element } = await setup();
    c['profile'].update((p) => (p ? { ...p, role: 'Jugador', venues: [] } : p));
    c['togglePerspective']();
    f.detectChanges();
    expect(c['isSelf']()).toBe(false);
    expect(c['ownsProfile']()).toBe(true);
    expect(c['profile']()?.role).toBe('Jugador');
    expect(element.querySelector('[aria-label*="Volver a vista propia"]')).not.toBeNull();
    expect(element.querySelector('.avatar-change')).toBeNull();
    c['togglePerspective']();
    f.detectChanges();
    expect(c['isSelf']()).toBe(true);
    expect(element.querySelector('.avatar-change')).not.toBeNull();
  });
  it('no convierte un perfil ajeno en propio al alternar la vista', async () => {
    const { f, c, element } = await setup();
    f.componentRef.setInput('userId', 'owner-b');
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    c['togglePerspective']();
    expect(c['ownsProfile']()).toBe(false);
    expect(c['isSelf']()).toBe(false);
    expect(element.querySelector('.btn-perspective-eye')).toBeNull();
    expect(element.querySelector('.avatar-change')).toBeNull();
  });
  it('permite cerrar presentación y alternarla con editar perfil sin superponer formularios', async () => {
    const { c } = await setup();
    c['openSettings']();
    expect(c['settingsOpen']()).toBe(true);
    c['startEditingInfo']();
    expect(c['settingsOpen']()).toBe(false);
    expect(c['editingInfo']()).toBe(true);
    c['openSettings']();
    expect(c['editingInfo']()).toBe(false);
    expect(c['settingsOpen']()).toBe(true);
    c['openSettings']();
    expect(c['settingsOpen']()).toBe(false);
  });
  it('muestra un error real en lugar de fabricar perfiles, fotos de sedes o seguidores', async () => {
    const { api, c } = await setup();
    api.profile.mockReturnValue(throwError(() => ({ status: 503 })));
    await c['load']();
    expect(c['profile']()).toBeNull();
    expect(c['posts']()).toHaveLength(0);
    expect(c['error']()).toContain('No pudimos cargar');
  });

  it('adjunta imágenes y PDFs vía SecureFileService con previsualización, texto alternativo y opción de quitar', async () => {
    const { f, c, api, secureFiles, element } = await setup();
    const imgFile = new File([new Uint8Array(2048)], 'cancha.png', { type: 'image/png' });
    const pdfFile = new File([new Uint8Array(4096)], 'bases.pdf', { type: 'application/pdf' });
    const fakeInput = { files: [imgFile, pdfFile], value: 'fake' } as unknown as HTMLInputElement;

    await c['selectPostAttachments'](fakeInput, 'composer');
    f.detectChanges();

    expect(secureFiles.uploadFile).toHaveBeenCalledTimes(2);
    expect(c['draftAttachments']()).toHaveLength(2);
    expect(element.querySelector('.draft-attachments-list')).not.toBeNull();

    const firstKey = c['draftAttachments']()[0].key;
    c['updateAttachmentAltText'](firstKey, 'Foto nocturna de la losa', 'composer');
    const secondKey = c['draftAttachments']()[1].key;
    await c['removeDraftAttachment'](secondKey, 'composer');
    expect(secureFiles.deleteFile).toHaveBeenCalledWith(
      '00000000-0000-0000-0000-000000000002',
      'Adjunto retirado del borrador',
    );

    const created: CommunityPost = {
      id: 'post-1',
      authorId: 'owner-a',
      text: 'Nueva promo',
      photos: [],
      createdAt: '2026-11-25T15:10:00Z',
      attachments: [
        {
          id: '00000000-0000-0000-0000-000000000001',
          mimeType: 'image/png',
          extension: 'png',
          sizeBytes: 2048,
          widthPx: 1200,
          heightPx: 800,
          altText: 'Foto nocturna de la losa',
          image: true,
          url: '/api/files/00000000-0000-0000-0000-000000000001/content',
          srcSet:
            '/api/files/00000000-0000-0000-0000-000000000001/content?w=480 480w, /api/files/00000000-0000-0000-0000-000000000001/content 1200w',
          webpSrcSet: null,
          downloadUrl: '/api/files/00000000-0000-0000-0000-000000000001/content?disp=attachment',
        },
      ],
    };
    api.publish.mockReturnValue(of(created));
    c['text'] = 'Nueva promo';
    await c['publish']();
    f.detectChanges();

    expect(api.publish).toHaveBeenCalledWith(
      'Nueva promo',
      [],
      [
        {
          fileId: '00000000-0000-0000-0000-000000000001',
          altText: 'Foto nocturna de la losa',
        },
      ],
    );
    const img = element.querySelector('.post-attachment-figure img') as HTMLImageElement | null;
    expect(img).not.toBeNull();
    expect(img?.getAttribute('loading')).toBe('lazy');
    expect(img?.getAttribute('srcset')).toContain('480w');
    expect(img?.getAttribute('alt')).toBe('Foto nocturna de la losa');
  });

  it('rechaza archivos bloqueados (.exe/.svg) y respeta el máximo de 5 adjuntos por publicación', async () => {
    const { c, secureFiles } = await setup();
    const blocked = new File([new Uint8Array(64)], 'script.svg', { type: 'image/svg+xml' });
    await c['selectPostAttachments'](
      { files: [blocked], value: '' } as unknown as HTMLInputElement,
      'composer',
    );
    expect(c['actionError']()).toContain('bloqueados');
    expect(secureFiles.uploadFile).not.toHaveBeenCalled();

    const sixFiles = Array.from(
      { length: 6 },
      (_, idx) => new File([new Uint8Array(512)], `foto-${idx}.png`, { type: 'image/png' }),
    );
    await c['selectPostAttachments'](
      { files: sixFiles, value: '' } as unknown as HTMLInputElement,
      'composer',
    );
    expect(c['draftAttachments']()).toHaveLength(5);
    expect(c['actionError']()).toContain('máximo de 5');
  });

  it('permite editar y eliminar solo al autor y renderiza documentos adjuntos seguros', async () => {
    const existingPost: CommunityPost = {
      id: 'post-edit-1',
      authorId: 'owner-a',
      text: 'Bases del torneo',
      photos: [],
      createdAt: '2026-11-25T15:00:00Z',
      attachments: [
        {
          id: 'doc-1',
          mimeType: 'application/pdf',
          extension: 'pdf',
          sizeBytes: 15000,
          widthPx: null,
          heightPx: null,
          altText: 'Reglamento 2026',
          image: false,
          url: '/api/files/doc-1/content',
          srcSet: null,
          webpSrcSet: null,
          downloadUrl: '/api/files/doc-1/content?disp=attachment',
        },
      ],
    };

    const { f, c, api, element } = await setup([existingPost], 'owner-a');
    expect(element.querySelector('.post-attachment-doc')?.textContent).toContain('Reglamento 2026');
    expect(element.querySelector('.post-menu-btn')).not.toBeNull();

    c['startEditPost'](existingPost);
    f.detectChanges();
    c['editingPostText'].set('Bases actualizadas');
    const updatedPost: CommunityPost = {
      ...existingPost,
      text: 'Bases actualizadas',
      updatedAt: '2026-11-25T15:20:00Z',
    };
    api.updatePost.mockReturnValue(of(updatedPost));
    await c['saveEditPost'](existingPost);
    f.detectChanges();

    expect(api.updatePost).toHaveBeenCalledWith('post-edit-1', 'Bases actualizadas', [
      { fileId: 'doc-1', altText: 'Reglamento 2026' },
    ]);
    expect(element.querySelector('.post-date')?.textContent).toContain('Editada');

    // Visitante ajeno no ve opciones de edición/eliminación
    const visitor = await setup([existingPost], 'other-user');
    expect(visitor.element.querySelector('.post-menu-btn')).toBeNull();
  });
});
