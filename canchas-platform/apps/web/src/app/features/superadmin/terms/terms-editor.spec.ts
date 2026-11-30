import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { TermsEditorComponent } from './terms-editor';
import { TermsAdminService, TermsData } from '@core/services/terms-admin.service';

describe('TermsEditorComponent', () => {
  let component: TermsEditorComponent;
  let fixture: ComponentFixture<TermsEditorComponent>;
  let termsService: TermsAdminService;

  const mockTerms: TermsData = {
    tipo: 'terminos',
    version: '2026-11-30',
    contenido: '<p>Términos originales</p>',
    actualizadoEn: '2026-11-30T10:00:00Z',
    actualizadoPor: 'Super Admin',
  };

  const mockPrivacy: TermsData = {
    tipo: 'privacidad',
    version: '2026-11-30',
    contenido: '<p>Políticas de privacidad</p>',
    actualizadoEn: '2026-11-30T10:00:00Z',
    actualizadoPor: 'Super Admin',
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TermsEditorComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: TermsAdminService,
          useValue: {
            getTerms: vi.fn().mockReturnValue(of(mockTerms)),
            getDocument: vi.fn((type: string) =>
              of(type === 'privacidad' ? mockPrivacy : mockTerms),
            ),
            updateDocument: vi.fn((type: string, payload: any) =>
              of({
                tipo: type,
                version: payload.version,
                contenido: payload.contenido,
                actualizadoEn: '2026-12-01T12:00:00Z',
                actualizadoPor: 'Super Admin',
              }),
            ),
          },
        },
      ],
    }).compileComponents();

    termsService = TestBed.inject(TermsAdminService);
    fixture = TestBed.createComponent(TermsEditorComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('debe crearse y cargar los términos inicialmente', () => {
    expect(component).toBeTruthy();
    expect(termsService.getDocument).toHaveBeenCalledWith('terminos');
    expect((component as any).currentDocType()).toBe('terminos');
    expect((component as any).version()).toBe('2026-11-30');
    expect((component as any).content()).toBe('<p>Términos originales</p>');
  });

  it('debe cambiar de documento a políticas de privacidad', () => {
    component.switchDocType('privacidad');
    expect((component as any).currentDocType()).toBe('privacidad');
    expect(termsService.getDocument).toHaveBeenCalledWith('privacidad');
    expect((component as any).content()).toBe('<p>Políticas de privacidad</p>');
  });

  it('debe guardar cambios de políticas de privacidad', () => {
    component.switchDocType('privacidad');
    (component as any).version.set('2026-12-01');
    (component as any).content.set('<p>Políticas modificadas</p>');

    component.saveDocument();

    expect(termsService.updateDocument).toHaveBeenCalledWith('privacidad', {
      version: '2026-12-01',
      contenido: '<p>Políticas modificadas</p>',
    });
    expect((component as any).feedbackType()).toBe('success');
  });

  it('debe manejar error al guardar sin permisos', () => {
    vi.spyOn(termsService, 'updateDocument').mockReturnValue(throwError(() => ({ status: 403 })));

    component.saveDocument();

    expect((component as any).feedbackType()).toBe('error');
    expect((component as any).feedbackMessage()).toContain('No tienes permisos');
  });
});
