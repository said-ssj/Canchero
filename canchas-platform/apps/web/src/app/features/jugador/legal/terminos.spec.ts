import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { TermsPage } from './terminos';
import { TermsAdminService } from '@core/services/terms-admin.service';

describe('TermsPage', () => {
  let component: TermsPage;
  let fixture: ComponentFixture<TermsPage>;
  let termsService: TermsAdminService;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [TermsPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: TermsAdminService,
          useValue: {
            getTerms: vi.fn().mockReturnValue(
              of({
                version: '2026-11-30',
                contenido: '',
                actualizadoEn: '2026-11-30T10:00:00Z',
                actualizadoPor: 'Super Admin',
              }),
            ),
          },
        },
      ],
    }).compileComponents();

    termsService = TestBed.inject(TermsAdminService);
    fixture = TestBed.createComponent(TermsPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('debe crearse correctamente y consultar el backend para versión', () => {
    expect(component).toBeTruthy();
    expect(termsService.getTerms).toHaveBeenCalled();
    expect((component as any).version()).toBe('2026-11-30');
  });

  it('debe renderizar contenido dinámico cuando el backend provee HTML', () => {
    (component as any).rawContent.set(
      '<div id="terms-custom">Términos dinámicos actualizados</div>',
    );
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const elem = compiled.querySelector('#terms-custom');
    expect(elem).not.toBeNull();
    expect(elem?.textContent).toContain('Términos dinámicos actualizados');
  });
});
