import { TestBed } from '@angular/core/testing';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideHttpClient } from '@angular/common/http';
import { TermsAdminService, TermsData } from './terms-admin.service';
import { environment } from '@env/environment';

describe('TermsAdminService', () => {
  let service: TermsAdminService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [TermsAdminService, provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(TermsAdminService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('debe obtener los términos y condiciones mediante GET /terms', () => {
    const mockData: TermsData = {
      version: '2026-11-30',
      contenido: '<p>Términos de servicio</p>',
      actualizadoEn: '2026-11-30T10:00:00Z',
      actualizadoPor: 'Super Admin',
    };

    service.getTerms().subscribe((data) => {
      expect(data).toEqual(mockData);
    });

    const req = httpMock.expectOne(`${environment.apiUrl}/terms`);
    expect(req.request.method).toBe('GET');
    req.flush(mockData);
  });

  it('debe obtener la política de privacidad mediante GET /terms/document/privacidad', () => {
    const mockData: TermsData = {
      tipo: 'privacidad',
      version: '2026-11-30',
      contenido: '<p>Política de privacidad</p>',
      actualizadoEn: '2026-11-30T10:00:00Z',
      actualizadoPor: 'Super Admin',
    };

    service.getDocument('privacidad').subscribe((data) => {
      expect(data).toEqual(mockData);
    });

    const req = httpMock.expectOne(`${environment.apiUrl}/terms/document/privacidad`);
    expect(req.request.method).toBe('GET');
    req.flush(mockData);
  });

  it('debe actualizar la política de privacidad mediante PUT /terms/document/privacidad', () => {
    const payload = {
      version: '2026-12-01',
      contenido: '<p>Privacidad actualizada</p>',
    };

    const mockResponse: TermsData = {
      tipo: 'privacidad',
      version: '2026-12-01',
      contenido: '<p>Privacidad actualizada</p>',
      actualizadoEn: '2026-12-01T12:00:00Z',
      actualizadoPor: 'Super Admin',
    };

    service.updateDocument('privacidad', payload).subscribe((data) => {
      expect(data.version).toBe('2026-12-01');
      expect(data.contenido).toBe('<p>Privacidad actualizada</p>');
    });

    const req = httpMock.expectOne(`${environment.apiUrl}/terms/document/privacidad`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual(payload);
    req.flush(mockResponse);
  });
});
