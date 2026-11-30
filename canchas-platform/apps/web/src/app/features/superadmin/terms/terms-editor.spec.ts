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
    version: '2026-11-30',
    contenido: '<p>Términos originales</p>',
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
            updateTerms: vi.fn().mockReturnValue(
              of({
                ...mockTerms,
                version: '2026-12-01',
                contenido: '<p>Términos modificados</p>',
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

  it('debe crearse y cargar los términos iniciales', () => {
    expect(component).toBeTruthy();
    expect(termsService.getTerms).toHaveBeenCalled();
    expect((component as any).version()).toBe('2026-11-30');
    expect((component as any).content()).toBe('<p>Términos originales</p>');
  });

  it('debe alternar pestañas entre edición y vista previa', () => {
    expect((component as any).activeTab()).toBe('edit');
    (component as any).activeTab.set('preview');
    expect((component as any).activeTab()).toBe('preview');
  });

  it('debe guardar términos modificados exitosamente', () => {
    (component as any).version.set('2026-12-01');
    (component as any).content.set('<p>Términos modificados</p>');

    component.saveTerms();

    expect(termsService.updateTerms).toHaveBeenCalledWith({
      version: '2026-12-01',
      contenido: '<p>Términos modificados</p>',
    });
    expect((component as any).feedbackType()).toBe('success');
  });

  it('debe manejar error cuando falla la actualización', () => {
    vi.spyOn(termsService, 'updateTerms').mockReturnValue(throwError(() => ({ status: 403 })));

    component.saveTerms();

    expect((component as any).feedbackType()).toBe('error');
    expect((component as any).feedbackMessage()).toContain('No tienes permisos');
  });
});
