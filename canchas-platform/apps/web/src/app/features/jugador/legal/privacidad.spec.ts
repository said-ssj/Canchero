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
      '<h2>Políticas de privacidad dinámicas</h2><img src="x" onerror="alert(1)"><script>alert(2)</script>',
    );
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    // Angular sanitiza: conserva el formato y quita scripts y manejadores de eventos.
    expect(compiled.querySelector('h2')?.textContent).toContain(
      'Políticas de privacidad dinámicas',
    );
    expect(compiled.querySelector('script')).toBeNull();
    expect(compiled.querySelector('img')?.getAttribute('onerror')).toBeNull();
  });
});
