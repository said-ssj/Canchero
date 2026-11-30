import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { PrivacyPage } from './privacidad';
import { TermsAdminService } from '@core/services/terms-admin.service';

describe('PrivacyPage', () => {
  let component: PrivacyPage;
  let fixture: ComponentFixture<PrivacyPage>;
  let termsService: TermsAdminService;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PrivacyPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: TermsAdminService,
          useValue: {
            getDocument: vi.fn().mockReturnValue(
              of({
                tipo: 'privacidad',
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
    fixture = TestBed.createComponent(PrivacyPage);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('debe crearse correctamente y consultar el backend para privacidad', () => {
    expect(component).toBeTruthy();
    expect(termsService.getDocument).toHaveBeenCalledWith('privacidad');
    expect((component as any).version()).toBe('2026-11-30');
  });

  it('debe renderizar contenido dinámico cuando el backend provee HTML de privacidad', () => {
    (component as any).rawContent.set(
      '<div id="privacy-custom">Políticas de privacidad dinámicas</div>',
    );
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    const elem = compiled.querySelector('#privacy-custom');
    expect(elem).not.toBeNull();
    expect(elem?.textContent).toContain('Políticas de privacidad dinámicas');
  });
});
