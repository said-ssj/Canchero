import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideNoopAnimations } from '@angular/platform-browser/animations';
import { provideRouter } from '@angular/router';
import { environment } from '@env/environment';
import { OwnerVerificationPage } from './owner-verification';

describe('OwnerVerificationPage', () => {
  let fixture: ComponentFixture<OwnerVerificationPage>;
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [OwnerVerificationPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        provideNoopAnimations(),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(OwnerVerificationPage);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('carga el borrador con código único anti-fraude, stepper de 5 capas y aviso legal para abogado', async () => {
    fixture.detectChanges();
    const req = httpMock.expectOne(`${environment.apiUrl}/owner-verification/me`);
    expect(req.request.method).toBe('GET');
    req.flush({
      id: 'app-1',
      userId: 'user-1',
      venueId: null,
      status: 'BORRADOR',
      currentStep: 0,
      tipoTitular: 'PERSONA_NATURAL',
      dni: null,
      nombresCompletos: null,
      ruc: null,
      razonSocial: null,
      rucEstadoSunat: null,
      rucCondicionSunat: null,
      rucActividadEconomica: null,
      reniecValidado: false,
      sunatValidado: false,
      telefonoContacto: '987654321',
      telefonoVerificado: false,
      correoContacto: 'dueno@canchero.pe',
      correoVerificado: false,
      archivoDniFrente: null,
      archivoDniReverso: null,
      archivoSelfieDni: null,
      tipoDocumentoLocal: null,
      archivoDocumentoLocal: null,
      nombreSede: null,
      direccionDeclarada: null,
      distritoDeclarado: null,
      latitudDeclarada: null,
      longitudDeclarada: null,
      googleMapsUrl: null,
      codigoFotoUnico: 'CAN-4821',
      archivoFotoConCodigo: null,
      archivoFotoCanchaGps: null,
      gpsDistanciaMetros: null,
      gpsDentroTolerancia: null,
      videollamadaFecha: null,
      videollamadaEnlace: null,
      videollamadaEstado: 'PENDIENTE',
      visitaPresencialEstado: 'NO_PROGRAMADA',
      visitaPresencialNotas: null,
      metodoCobro: null,
      bancoNombre: null,
      cuentaMasked: null,
      yapeTelefono: null,
      titularCobroNombre: null,
      titularCobroDocumento: null,
      titularCoincide: false,
      declaracionJuradaAceptada: false,
      declaracionJuradaVersion: null,
      declaracionJuradaAceptadaEn: null,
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
    });

    await fixture.whenStable();
    fixture.detectChanges();

    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('CAN-4821');
    expect(text).toContain('1. Identidad');
    expect(text).toContain('5. Envío y declaración');
    expect(text).toContain('revisión de un abogado');
  });
});
