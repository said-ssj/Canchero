import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { SecureFileUploaderComponent } from './secure-file-uploader';

describe('SecureFileUploaderComponent', () => {
  let fixture: ComponentFixture<SecureFileUploaderComponent>;
  let component: SecureFileUploaderComponent;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [SecureFileUploaderComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();

    fixture = TestBed.createComponent(SecureFileUploaderComponent);
    component = fixture.componentInstance;
    component.context = 'COMMUNITY_POST';
    fixture.detectChanges();
  });

  it('muestra la zona de carga con límite del contexto y rechaza en cliente extensiones bloqueadas', async () => {
    const text = fixture.nativeElement.textContent as string;
    expect(text).toContain('0 / 5 archivos');

    const input = fixture.nativeElement.querySelector('input[type="file"]') as HTMLInputElement;
    expect(input.getAttribute('accept')).toContain('.docx');
    expect(input.getAttribute('accept')).toContain('.pdf');
    expect(input.getAttribute('accept')).not.toContain('.svg');

    // Simular intento con un .exe bloqueado en cliente (solo UX)
    const exeFile = new File(['MZ'], 'malicioso.exe', { type: 'application/x-msdownload' });
    component['enqueueFiles']([exeFile]);
    await Promise.resolve();
    fixture.detectChanges();

    expect(component.uploads().length).toBe(1);
    expect(component.uploads()[0].status()).toBe('rejected');
    expect(fixture.nativeElement.textContent).toContain('Rechazado');
    expect(fixture.nativeElement.textContent).toContain('.exe');
  });
});
