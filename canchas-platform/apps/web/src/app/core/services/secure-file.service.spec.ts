import { vi } from 'vitest';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '@env/environment';
import { SecureFileService } from './secure-file.service';

describe('SecureFileService', () => {
  let service: SecureFileService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), SecureFileService],
    });
    service = TestBed.inject(SecureFileService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('permite solo JPG, PNG, WebP, PDF y DOCX dentro de los límites confirmados y bloquea formatos peligrosos', () => {
    expect(
      service.validateClientFile(new File(['a'], 'foto.jpg', { type: 'image/jpeg' })).valid,
    ).toBe(true);
    expect(
      service.validateClientFile(new File(['a'], 'foto.png', { type: 'image/png' })).valid,
    ).toBe(true);
    expect(
      service.validateClientFile(new File(['a'], 'foto.webp', { type: 'image/webp' })).valid,
    ).toBe(true);
    expect(
      service.validateClientFile(new File(['a'], 'licencia.pdf', { type: 'application/pdf' }))
        .valid,
    ).toBe(true);
    expect(
      service.validateClientFile(
        new File(['a'], 'contrato.docx', {
          type: 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        }),
      ).valid,
    ).toBe(true);

    // Bloqueados explícitamente
    for (const bad of [
      'virus.exe',
      'script.js',
      'vector.svg',
      'pagina.html',
      'pack.zip',
      'macro.docm',
      'datos.xlsx',
    ]) {
      const check = service.validateClientFile(new File(['x'], bad));
      expect(check.valid).toBe(false);
    }

    // Límite de 5 MB imágenes y 10 MB documentos
    const overImage = new File([new Uint8Array(5 * 1024 * 1024 + 1)], 'grande.png', {
      type: 'image/png',
    });
    expect(service.validateClientFile(overImage).valid).toBe(false);

    const validDoc = new File([new Uint8Array(6 * 1024 * 1024)], 'contrato.docx');
    expect(service.validateClientFile(validDoc).valid).toBe(true);

    const overDoc = new File([new Uint8Array(10 * 1024 * 1024 + 1)], 'enorme.pdf');
    expect(service.validateClientFile(overDoc).valid).toBe(false);
  });

  it('consulta cuota y URL firmada en la API y permite cancelar una carga en curso', async () => {
    service.getQuota().subscribe((quota) => {
      expect(quota.maxImageBytes).toBe(5_242_880);
    });
    const quotaReq = httpMock.expectOne(`${environment.apiUrl}/files/quota`);
    expect(quotaReq.request.method).toBe('GET');
    quotaReq.flush({
      usedBytes: 0,
      limitBytes: 104_857_600,
      remainingBytes: 104_857_600,
      maxImageBytes: 5_242_880,
      maxDocumentBytes: 10_485_760,
    });

    service.getSignedUrl('file-1', 'inline').subscribe((res) => {
      expect(res.disposition).toBe('inline');
    });
    const signedReq = httpMock.expectOne(
      `${environment.apiUrl}/files/file-1/signed-url?disposition=inline`,
    );
    expect(signedReq.request.method).toBe('POST');
    signedReq.flush({
      fileId: 'file-1',
      url: '/api/files/file-1/content?uid=1&exp=2000&disp=inline&token=abc',
      expiresAt: '2026-11-25T16:00:00Z',
      ttlSeconds: 120,
      disposition: 'inline',
      mimeType: 'image/png',
      extension: 'png',
    });

    // Flujo de carga por chunks usando HttpClient (protegido por authInterceptor) con progreso y cancelación
    const handle = service.uploadFile(new File(['pngbytes'], 'cancha.png', { type: 'image/png' }), {
      context: 'CHAT_MESSAGE',
      resourceId: 'conv-1',
      preferDirectPresigned: false,
    });

    await Promise.resolve();
    const initReq = httpMock.expectOne(`${environment.apiUrl}/files/uploads/init`);
    expect(initReq.request.method).toBe('POST');
    initReq.flush({
      fileId: 'upload-123',
      estado: 'pendiente',
      uploadMode: 'CHUNKED_API',
      presignedUploadUrl: null,
      chunkSizeBytes: 1_048_576,
      totalChunks: 1,
      maxAllowedBytes: 5_242_880,
      bucket: 'canchero-private-media',
    });

    await Promise.resolve();
    const chunkReq = httpMock.expectOne(`${environment.apiUrl}/files/uploads/upload-123/chunks/0`);
    expect(chunkReq.request.method).toBe('PUT');
    expect(chunkReq.request.headers.get('Content-Type')).toBe('application/octet-stream');
    chunkReq.event({ type: 1 /* HttpEventType.UploadProgress */, loaded: 4, total: 8 });
    expect(handle.progress()).toBeGreaterThan(0);

    const cancelPromise = handle.cancel();
    expect(chunkReq.cancelled).toBe(true);
    const abortReq = httpMock.expectOne(`${environment.apiUrl}/files/uploads/upload-123/abort`);
    expect(abortReq.request.method).toBe('DELETE');
    abortReq.flush(null);

    await cancelPromise;
    await handle.done;
    expect(handle.status()).toBe('cancelled');
  });
  it('ends a stalled initialization with a visible retryable error', async () => {
    vi.useFakeTimers();
    const handle = service.uploadFile(new File(['abc'], 'image.png', { type: 'image/png' }), {
      context: 'PUBLIC_IMAGE',
    });
    const request = httpMock.expectOne(`${environment.apiUrl}/files/uploads/init`);
    await vi.advanceTimersByTimeAsync(30001);
    await handle.done;
    expect(request.cancelled).toBe(true);
    expect(handle.status()).toBe('error');
    expect(handle.error()).toContain('tardó demasiado');
  });
  it('preserves the scanner error and cleans up an upload that could not be verified', async () => {
    const handle = service.uploadFile(new File(['abc'], 'image.png', { type: 'image/png' }), {
      context: 'PUBLIC_IMAGE',
      preferDirectPresigned: false,
    });
    httpMock
      .expectOne(`${environment.apiUrl}/files/uploads/init`)
      .flush({ fileId: 'failed-scan', uploadMode: 'CHUNKED_API', chunkSizeBytes: 1048576 });
    await Promise.resolve();
    httpMock.expectOne(`${environment.apiUrl}/files/uploads/failed-scan/chunks/0`).flush(null);
    await Promise.resolve();
    httpMock
      .expectOne(`${environment.apiUrl}/files/uploads/failed-scan/complete`)
      .flush(
        { message: 'El servicio de escaneo antivirus no está disponible en este momento' },
        { status: 503, statusText: 'Unavailable' },
      );
    await Promise.resolve();
    expect(handle.status()).toBe('error');
    expect(handle.error()).toContain('antivirus');
    httpMock.expectOne(`${environment.apiUrl}/files/uploads/failed-scan/abort`).flush(null);
    expect(await handle.done).toBeNull();
  });
});
