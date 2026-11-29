import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { environment } from '@env/environment';
import { AdminVerificaciones } from './admin-verificaciones';

describe('AdminVerificaciones', () => {
  let fixture: ComponentFixture<AdminVerificaciones>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AdminVerificaciones],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideNoopAnimations()],
    }).compileComponents();

    fixture = TestBed.createComponent(AdminVerificaciones);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('carga cola administrativa, detalle, checklist por capa y visor seguro de documentos', async () => {
    fixture.detectChanges();

    httpMock.expectOne(`${environment.apiUrl}/owner-verification/admin/queue?status=ALL`).flush([
      {
        id: 'app-admin-1',
        userId: 'user-1',
        venueId: null,
        status: 'EN_REVISION',
        currentStep: 4,
        tipoTitular: 'PERSONA_NATURAL',
        dni: '44556677',
        nombresCompletos: 'Juan Perez',
        ruc: null,
        razonSocial: null,
        rucEstadoSunat: null,
        rucCondicionSunat: null,
        rucActividadEconomica: null,
        reniecValidado: false,
        sunatValidado: false,
        telefonoContacto: '987654321',
        telefonoVerificado: true,
        correoContacto: 'juan@canchero.pe',
        correoVerificado: true,
        archivoDniFrente: 'file-dni-1',
        archivoDniReverso: 'file-dni-2',
        archivoSelfieDni: 'file-selfie-3',
        tipoDocumentoLocal: 'LICENCIA_MUNICIPAL',
        archivoDocumentoLocal: 'file-local-4',
        nombreSede: 'Complejo San Isidro',
        direccionDeclarada: 'Av. Rivera Navarrete 500',
        distritoDeclarado: 'San Isidro',
        latitudDeclarada: -12.09,
        longitudDeclarada: -77.02,
        googleMapsUrl: null,
        codigoFotoUnico: 'CAN-7788',
        archivoFotoConCodigo: 'file-cod-5',
        archivoFotoCanchaGps: null,
        gpsDistanciaMetros: 85,
        gpsDentroTolerancia: true,
        videollamadaFecha: null,
        videollamadaEnlace: null,
        videollamadaEstado: 'PENDIENTE',
        visitaPresencialEstado: 'NO_PROGRAMADA',
        visitaPresencialNotas: null,
        metodoCobro: 'YAPE',
        bancoNombre: 'Yape',
        cuentaMasked: null,
        yapeTelefono: '987654321',
        titularCobroNombre: 'Juan Perez',
        titularCobroDocumento: '44556677',
        titularCoincide: true,
        declaracionJuradaAceptada: true,
        declaracionJuradaVersion: 'BORRADOR-LEGAL-V1',
        declaracionJuradaAceptadaEn: '2026-11-25T15:00:00Z',
        enDisputaDireccion: false,
        checklistCapa1Identidad: false,
        checklistCapa2Local: false,
        checklistCapa3Cancha: false,
        checklistCapa4Cobro: false,
        checklistCapa5Jurada: false,
        motivoDecision: null,
        revisadoEn: null,
        proximaReverificacionEn: null,
        createdAt: '2026-11-25T15:00:00Z',
        updatedAt: '2026-11-25T15:00:00Z',
      },
    ]);
    httpMock.expectOne(`${environment.apiUrl}/booking-protection/admin/reports`).flush([]);
    httpMock.expectOne(`${environment.apiUrl}/booking-protection/admin/payouts`).flush([]);

    await new Promise((r) => setTimeout(r, 0));
    httpMock.expectOne(`${environment.apiUrl}/owner-verification/admin/app-admin-1`).flush({
      application: {
        id: 'app-admin-1',
        userId: 'user-1',
        venueId: null,
        status: 'EN_REVISION',
        currentStep: 4,
        tipoTitular: 'PERSONA_NATURAL',
        dni: '44556677',
        nombresCompletos: 'Juan Perez',
        ruc: null,
        razonSocial: null,
        rucEstadoSunat: null,
        rucCondicionSunat: null,
        rucActividadEconomica: null,
        reniecValidado: false,
        sunatValidado: false,
        telefonoContacto: '987654321',
        telefonoVerificado: true,
        correoContacto: 'juan@canchero.pe',
        correoVerificado: true,
        archivoDniFrente: 'file-dni-1',
        archivoDniReverso: 'file-dni-2',
        archivoSelfieDni: 'file-selfie-3',
        tipoDocumentoLocal: 'LICENCIA_MUNICIPAL',
        archivoDocumentoLocal: 'file-local-4',
        nombreSede: 'Complejo San Isidro',
        direccionDeclarada: 'Av. Rivera Navarrete 500',
        distritoDeclarado: 'San Isidro',
        latitudDeclarada: -12.09,
        longitudDeclarada: -77.02,
        googleMapsUrl: null,
        codigoFotoUnico: 'CAN-7788',
        archivoFotoConCodigo: 'file-cod-5',
        archivoFotoCanchaGps: null,
        gpsDistanciaMetros: 85,
        gpsDentroTolerancia: true,
        videollamadaFecha: null,
        videollamadaEnlace: null,
        videollamadaEstado: 'PENDIENTE',
        visitaPresencialEstado: 'NO_PROGRAMADA',
        visitaPresencialNotas: null,
        metodoCobro: 'YAPE',
        bancoNombre: 'Yape',
        cuentaMasked: null,
        yapeTelefono: '987654321',
        titularCobroNombre: 'Juan Perez',
        titularCobroDocumento: '44556677',
        titularCoincide: true,
        declaracionJuradaAceptada: true,
        declaracionJuradaVersion: 'BORRADOR-LEGAL-V1',
        declaracionJuradaAceptadaEn: '2026-11-25T15:00:00Z',
        enDisputaDireccion: false,
        checklistCapa1Identidad: false,
        checklistCapa2Local: false,
        checklistCapa3Cancha: false,
        checklistCapa4Cobro: false,
        checklistCapa5Jurada: false,
        motivoDecision: null,
        revisadoEn: null,
        proximaReverificacionEn: null,
        createdAt: '2026-11-25T15:00:00Z',
        updatedAt: '2026-11-25T15:00:00Z',
      },
      history: [],
    });

    await new Promise((r) => setTimeout(r, 0));
    await fixture.whenStable();
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('Complejo San Isidro');
    expect(text).toContain('CAN-7788');
    expect(text).toContain('Visor seguro de documentos');

    void fixture.componentInstance.openSecureDocument('file-dni-1', 'DNI Frente');
    await new Promise((r) => setTimeout(r, 0));
    const docReq = httpMock.expectOne(
      `${environment.apiUrl}/owner-verification/admin/app-admin-1/documents/file-dni-1/viewer-url`,
    );
    expect(docReq.request.method).toBe('POST');
    docReq.flush({
      fileId: 'file-dni-1',
      url: '/api/files/file-dni-1/content?uid=admin&exp=2000&disp=inline&token=sig',
      expiresAt: '2026-11-25T15:01:00Z',
      ttlSeconds: 60,
      disposition: 'inline',
      mimeType: 'image/jpeg',
      extension: 'jpg',
    });

    await new Promise((r) => setTimeout(r, 0));
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.componentInstance.docPreview()?.label).toBe('DNI Frente');
  });
});
