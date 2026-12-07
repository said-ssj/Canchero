import { HttpClient, HttpErrorResponse, HttpEventType } from '@angular/common/http';
import { Injectable, WritableSignal, inject, signal } from '@angular/core';
import { environment } from '@env/environment';
import { firstValueFrom, timeout, TimeoutError } from 'rxjs';

export type SecureFileContext =
  'CHAT_MESSAGE' | 'COMMUNITY_POST' | 'OWNER_VERIFICATION' | 'PUBLIC_IMAGE';

export type SecureUploadStatus =
  'validating' | 'uploading' | 'scanning' | 'clean' | 'rejected' | 'cancelled' | 'error';

export interface UploadInitResponse {
  fileId: string;
  estado: 'pendiente';
  uploadMode: 'PRESIGNED_DIRECT' | 'CHUNKED_API';
  presignedUploadUrl: string | null;
  chunkSizeBytes: number;
  totalChunks: number;
  maxAllowedBytes: number;
  bucket: string;
}

export interface SecureFileMetadata {
  id: string;
  context: SecureFileContext;
  resourceId: string | null;
  subType: string | null;
  estado: 'pendiente' | 'limpio' | 'rechazado' | 'eliminado';
  mimeType: string | null;
  extension: string | null;
  sizeBytes: number;
  sha256: string | null;
  widthPx: number | null;
  heightPx: number | null;
  gpsLatitude: number | null;
  gpsLongitude: number | null;
  gpsCapturedAt: string | null;
  antivirusStatus: string | null;
  antivirusEngine: string | null;
  sensitive: boolean;
  retentionUntil: string | null;
  createdAt: string;
}

export interface SignedUrlResponse {
  fileId: string;
  url: string;
  expiresAt: string;
  ttlSeconds: number;
  disposition: 'inline' | 'attachment';
  mimeType: string;
  extension: string;
}

export interface QuotaInfo {
  usedBytes: number;
  limitBytes: number;
  remainingBytes: number;
  maxImageBytes: number;
  maxDocumentBytes: number;
}

export interface ClientValidationResult {
  valid: boolean;
  error?: string;
  isImage: boolean;
  extension: string;
}

export interface SecureUploadOptions {
  context: SecureFileContext;
  resourceId?: string | null;
  subType?: string | null;
  preferDirectPresigned?: boolean;
}

export interface SecureUploadHandle {
  readonly id: string;
  readonly file: File;
  readonly previewUrl: string | null;
  readonly isImage: boolean;
  readonly progress: WritableSignal<number>;
  readonly status: WritableSignal<SecureUploadStatus>;
  readonly error: WritableSignal<string | null>;
  readonly result: WritableSignal<SecureFileMetadata | null>;
  cancel: () => Promise<void>;
  done: Promise<SecureFileMetadata | null>;
  disposePreview: () => void;
}

export const ALLOWED_IMAGE_EXTENSIONS = ['jpg', 'jpeg', 'png', 'webp'] as const;
export const ALLOWED_DOCUMENT_EXTENSIONS = ['pdf', 'docx'] as const;
export const ALLOWED_FILE_EXTENSIONS = [
  ...ALLOWED_IMAGE_EXTENSIONS,
  ...ALLOWED_DOCUMENT_EXTENSIONS,
] as const;

export const MAX_IMAGE_BYTES = 5 * 1024 * 1024;
export const MAX_DOCUMENT_BYTES = 10 * 1024 * 1024;
export const DEFAULT_CHUNK_BYTES = 1024 * 1024;

export const MAX_FILES_BY_CONTEXT: Record<SecureFileContext, number> = {
  CHAT_MESSAGE: 5,
  COMMUNITY_POST: 5,
  OWNER_VERIFICATION: 10,
  PUBLIC_IMAGE: 50,
};

const BLOCKED_EXTENSIONS = new Set([
  'exe',
  'dll',
  'bat',
  'cmd',
  'sh',
  'bash',
  'ps1',
  'msi',
  'apk',
  'jar',
  'js',
  'mjs',
  'cjs',
  'ts',
  'vbs',
  'svg',
  'svgz',
  'html',
  'htm',
  'xhtml',
  'xml',
  'zip',
  'rar',
  '7z',
  'tar',
  'gz',
  'docm',
  'xlsm',
  'pptm',
  'dotm',
]);

@Injectable({ providedIn: 'root' })
export class SecureFileService {
  private readonly http = inject(HttpClient);
  private readonly apiBase = `${environment.apiUrl}/files`;

  /**
   * Validación rápida en cliente (solo para UX; la validación autoritativa se hace en backend).
   */
  validateClientFile(file: File): ClientValidationResult {
    const ext = this.extractExtension(file.name);
    if (!ext) {
      return {
        valid: false,
        isImage: false,
        extension: '',
        error: 'El archivo debe tener una extensión válida (JPG, PNG, WebP, PDF o DOCX).',
      };
    }

    if (BLOCKED_EXTENSIONS.has(ext)) {
      return {
        valid: false,
        isImage: false,
        extension: ext,
        error: `Por seguridad, los archivos .${ext} están bloqueados.`,
      };
    }

    const isImage = (ALLOWED_IMAGE_EXTENSIONS as readonly string[]).includes(ext);
    const isDocument = (ALLOWED_DOCUMENT_EXTENSIONS as readonly string[]).includes(ext);
    if (!isImage && !isDocument) {
      return {
        valid: false,
        isImage: false,
        extension: ext,
        error: 'Solo se permiten imágenes JPG, PNG, WebP y documentos PDF o DOCX.',
      };
    }

    if (file.size <= 0) {
      return {
        valid: false,
        isImage,
        extension: ext,
        error: 'El archivo está vacío.',
      };
    }

    const maxBytes = isImage ? MAX_IMAGE_BYTES : MAX_DOCUMENT_BYTES;
    if (file.size > maxBytes) {
      const mb = Math.round(maxBytes / (1024 * 1024));
      return {
        valid: false,
        isImage,
        extension: ext,
        error: `El archivo supera el límite máximo de ${mb} MB para ${isImage ? 'imágenes' : 'documentos'}.`,
      };
    }

    return { valid: true, isImage, extension: ext };
  }

  createPreviewUrl(file: File): string | null {
    const check = this.validateClientFile(file);
    if (!check.valid || !check.isImage) {
      return null;
    }
    try {
      return URL.createObjectURL(file);
    } catch {
      return null;
    }
  }

  revokePreviewUrl(url: string | null): void {
    if (!url) return;
    try {
      URL.revokeObjectURL(url);
    } catch {
      // Sin efecto en entornos sin soporte de revokeObjectURL
    }
  }

  /**
   * Inicia una carga segura con soporte de URL prefirmada directa o transferencia por chunks,
   * barra de progreso en tiempo real y cancelación limpia.
   */
  uploadFile(file: File, options: SecureUploadOptions): SecureUploadHandle {
    const validation = this.validateClientFile(file);
    const previewUrl = validation.valid && validation.isImage ? this.createPreviewUrl(file) : null;
    const progress = signal(0);
    const status = signal<SecureUploadStatus>(validation.valid ? 'validating' : 'rejected');
    const error = signal<string | null>(validation.valid ? null : (validation.error ?? null));
    const result = signal<SecureFileMetadata | null>(null);

    let cancelled = false;
    let remoteFileId: string | null = null;
    let activeChunkCancel: (() => void) | null = null;
    let activeXhr: XMLHttpRequest | null = null;

    const cancel = async (): Promise<void> => {
      if (cancelled || status() === 'clean' || status() === 'rejected') {
        return;
      }
      cancelled = true;
      status.set('cancelled');
      error.set('Subida cancelada por el usuario.');
      activeChunkCancel?.();
      activeChunkCancel = null;
      activeXhr?.abort();
      activeXhr = null;
      if (remoteFileId) {
        try {
          await firstValueFrom(
            this.http
              .delete<void>(`${this.apiBase}/uploads/${remoteFileId}/abort`)
              .pipe(timeout(5000)),
          );
        } catch {
          // Limpieza best-effort en backend
        }
      }
    };

    const done = (async (): Promise<SecureFileMetadata | null> => {
      if (!validation.valid) {
        return null;
      }

      try {
        const totalChunks = Math.max(1, Math.ceil(file.size / DEFAULT_CHUNK_BYTES));
        const preferredMode =
          options.preferDirectPresigned !== false && totalChunks === 1
            ? 'PRESIGNED_DIRECT'
            : 'CHUNKED_API';

        const init = await firstValueFrom(
          this.http
            .post<UploadInitResponse>(`${this.apiBase}/uploads/init`, {
              context: options.context,
              resourceId: options.resourceId ?? null,
              subType: options.subType ?? null,
              originalName: file.name,
              declaredMimeType: file.type || null,
              declaredSizeBytes: file.size,
              totalChunks,
              preferredMode,
            })
            .pipe(timeout(30000)),
        );

        remoteFileId = init.fileId;
        if (cancelled) {
          try {
            await firstValueFrom(
              this.http
                .delete<void>(`${this.apiBase}/uploads/${remoteFileId}/abort`)
                .pipe(timeout(5000)),
            );
          } catch {
            /* best effort */
          }
          return null;
        }
        status.set('uploading');

        if (init.uploadMode === 'PRESIGNED_DIRECT' && init.presignedUploadUrl) {
          await this.uploadViaPresignedUrl(
            init.presignedUploadUrl,
            file,
            (pct) => progress.set(Math.min(90, Math.round(pct * 0.9))),
            (xhr) => {
              activeXhr = xhr;
            },
          );
        } else {
          const chunkSize = Math.max(65_536, init.chunkSizeBytes || DEFAULT_CHUNK_BYTES);
          const count = Math.max(1, Math.ceil(file.size / chunkSize));
          let uploadedBytes = 0;

          for (let idx = 0; idx < count; idx++) {
            if (cancelled) return null;
            const start = idx * chunkSize;
            const end = Math.min(file.size, start + chunkSize);
            const slice = file.slice(start, end);

            await this.uploadChunkViaHttp(
              `${this.apiBase}/uploads/${init.fileId}/chunks/${idx}`,
              slice,
              () => cancelled,
              (loadedInChunk) => {
                const overall = Math.min(1, (uploadedBytes + loadedInChunk) / file.size);
                progress.set(Math.min(90, Math.round(overall * 90)));
              },
              (cancelFn) => {
                activeChunkCancel = cancelFn;
              },
            );
            activeChunkCancel = null;
            uploadedBytes += end - start;
            progress.set(Math.min(90, Math.round((uploadedBytes / file.size) * 90)));
          }
        }

        if (cancelled) return null;
        status.set('scanning');
        progress.set(95);

        const metadata = await firstValueFrom(
          this.http
            .post<SecureFileMetadata>(`${this.apiBase}/uploads/${init.fileId}/complete`, {})
            .pipe(timeout(60000)),
        );

        if (cancelled) return null;
        if (metadata.estado !== 'limpio')
          throw new Error('El archivo no terminó su verificación. Reintenta la carga.');
        progress.set(100);
        status.set('clean');
        result.set(metadata);
        return metadata;
      } catch (err) {
        if (cancelled) {
          return null;
        }
        const message = this.extractErrorMessage(err);
        const isSecurityRejection =
          err instanceof HttpErrorResponse &&
          (err.status === 415 || err.status === 422 || err.status === 400);
        status.set(isSecurityRejection ? 'rejected' : 'error');
        error.set(message);
        if (remoteFileId) {
          try {
            await firstValueFrom(
              this.http
                .delete<void>(`${this.apiBase}/uploads/${remoteFileId}/abort`)
                .pipe(timeout(5000)),
            );
          } catch {
            /* best effort */
          }
        }
        return null;
      }
    })();

    return {
      id: `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`,
      file,
      previewUrl,
      isImage: validation.isImage,
      progress,
      status,
      error,
      result,
      cancel,
      done,
      disposePreview: () => this.revokePreviewUrl(previewUrl),
    };
  }

  getQuota() {
    return this.http.get<QuotaInfo>(`${this.apiBase}/quota`);
  }

  getSignedUrl(fileId: string, disposition: 'inline' | 'attachment' = 'attachment') {
    return this.http.post<SignedUrlResponse>(
      `${this.apiBase}/${fileId}/signed-url`,
      {},
      { params: { disposition } },
    );
  }

  resolveContentUrl(signedPathOrUrl: string): string {
    if (signedPathOrUrl.startsWith('http://') || signedPathOrUrl.startsWith('https://')) {
      return signedPathOrUrl;
    }
    const apiRoot = environment.apiUrl.replace(/\/api\/?$/, '');
    return `${apiRoot}${signedPathOrUrl.startsWith('/') ? '' : '/'}${signedPathOrUrl}`;
  }

  deleteFile(fileId: string, reason = 'Eliminado por el usuario') {
    return this.http.delete<void>(`${this.apiBase}/${fileId}`, { params: { reason } });
  }

  private uploadViaPresignedUrl(
    url: string,
    file: File,
    onProgress: (percent: number) => void,
    registerXhr: (xhr: XMLHttpRequest) => void,
  ): Promise<void> {
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      registerXhr(xhr);
      xhr.open('PUT', url, true);
      xhr.timeout = 60000;
      xhr.ontimeout = () => reject(new Error('La carga tardó demasiado. Reintenta el archivo.'));
      xhr.setRequestHeader('x-upsert', 'true');
      xhr.upload.onprogress = (ev) => {
        if (ev.lengthComputable && ev.total > 0) {
          onProgress(Math.round((ev.loaded / ev.total) * 100));
        }
      };
      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) {
          resolve();
        } else {
          reject(new Error(`Error al subir al almacenamiento (${xhr.status})`));
        }
      };
      xhr.onerror = () => reject(new Error('Error de red al subir al almacenamiento'));
      xhr.onabort = () => reject(new Error('Subida cancelada'));

      const form = new FormData();
      form.append('cacheControl', '3600');
      form.append('', file);
      xhr.send(form);
    });
  }

  private uploadChunkViaHttp(
    url: string,
    chunk: Blob,
    isCancelled: () => boolean,
    onChunkBytesProgress: (loadedBytes: number) => void,
    registerCancel: (cancelFn: () => void) => void,
  ): Promise<void> {
    return new Promise((resolve, reject) => {
      if (isCancelled()) {
        reject(new Error('Subida cancelada'));
        return;
      }
      let settled = false;
      const sub = this.http
        .put<void>(url, chunk, {
          headers: { 'Content-Type': 'application/octet-stream' },
          observe: 'events',
          reportProgress: true,
        })
        .pipe(timeout({ each: 30000 }))
        .subscribe({
          next: (event) => {
            if (event.type === HttpEventType.UploadProgress) {
              onChunkBytesProgress(event.loaded);
            } else if (event.type === HttpEventType.Response && !settled) {
              settled = true;
              resolve();
            }
          },
          error: (err) => {
            if (!settled) {
              settled = true;
              reject(err);
            }
          },
          complete: () => {
            if (!settled) {
              settled = true;
              if (isCancelled()) {
                reject(new Error('Subida cancelada'));
              } else {
                resolve();
              }
            }
          },
        });
      registerCancel(() => {
        sub.unsubscribe();
        if (!settled) {
          settled = true;
          reject(new Error('Subida cancelada'));
        }
      });
    });
  }

  private extractExtension(fileName: string): string {
    const clean = (fileName || '').trim();
    const dot = clean.lastIndexOf('.');
    if (dot < 0 || dot === clean.length - 1) return '';
    return clean.slice(dot + 1).toLowerCase();
  }

  private extractErrorMessage(err: unknown): string {
    if (err instanceof TimeoutError) return 'La carga tardó demasiado. Reintenta el archivo.';
    if (err instanceof HttpErrorResponse) {
      if (typeof err.error?.message === 'string' && err.error.message.trim()) {
        return err.error.message;
      }
      if (err.status === 413) {
        return 'El archivo supera el límite máximo permitido.';
      }
      if (err.status === 429) {
        return 'Has enviado demasiados archivos en poco tiempo. Espera un minuto.';
      }
      if (err.status === 503) {
        return 'El servicio de verificación antivirus no está disponible en este momento.';
      }
    }
    if (err instanceof Error && err.message) {
      return err.message;
    }
    return 'No se pudo completar la carga segura del archivo.';
  }
}
