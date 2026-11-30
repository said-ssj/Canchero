import { Component, OnInit, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { TermsAdminService } from '@core/services/terms-admin.service';

export type LegalDocType = 'terminos' | 'privacidad';

@Component({
  standalone: true,
  selector: 'app-terms-editor',
  imports: [CommonModule, RouterLink],
  templateUrl: './terms-editor.html',
  styleUrl: './terms-editor.css',
})
export class TermsEditorComponent implements OnInit {
  private readonly termsService = inject(TermsAdminService);

  protected readonly currentDocType = signal<LegalDocType>('terminos');
  protected readonly version = signal('2026-11-30');
  protected readonly content = signal('');
  protected readonly lastUpdated = signal<string | null>(null);
  protected readonly updatedBy = signal<string | null>(null);

  protected readonly activeTab = signal<'edit' | 'preview'>('edit');
  protected readonly loading = signal(false);
  protected readonly saving = signal(false);
  protected readonly feedbackMessage = signal('');
  protected readonly feedbackType = signal<'success' | 'error'>('success');

  ngOnInit(): void {
    this.loadDocument(this.currentDocType());
  }

  switchDocType(type: LegalDocType): void {
    if (this.currentDocType() === type) return;
    this.currentDocType.set(type);
    this.feedbackMessage.set('');
    this.loadDocument(type);
  }

  loadDocument(type: LegalDocType): void {
    this.loading.set(true);
    this.termsService.getDocument(type).subscribe({
      next: (data) => {
        this.loading.set(false);
        if (data) {
          this.version.set(data.version || '2026-11-30');
          this.content.set(data.contenido || '');
          this.lastUpdated.set(data.actualizadoEn || null);
          this.updatedBy.set(data.actualizadoPor || null);
        }
      },
      error: () => {
        this.loading.set(false);
        this.feedbackMessage.set(
          `No se pudo cargar el documento de ${type === 'terminos' ? 'términos' : 'privacidad'} desde el servidor.`,
        );
        this.feedbackType.set('error');
      },
    });
  }

  onVersionChange(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.version.set(input.value);
  }

  onContentChange(event: Event): void {
    const textarea = event.target as HTMLTextAreaElement;
    this.content.set(textarea.value);
  }

  saveDocument(): void {
    if (!this.version().trim()) {
      this.feedbackMessage.set('La versión no puede estar vacía.');
      this.feedbackType.set('error');
      return;
    }

    const type = this.currentDocType();
    this.saving.set(true);
    this.feedbackMessage.set('');
    this.termsService
      .updateDocument(type, {
        version: this.version().trim(),
        contenido: this.content(),
      })
      .subscribe({
        next: (res) => {
          this.saving.set(false);
          const nombreDoc =
            type === 'terminos' ? 'Términos y condiciones' : 'Políticas de privacidad';
          this.feedbackMessage.set(`${nombreDoc} actualizados con éxito.`);
          this.feedbackType.set('success');
          if (res) {
            this.version.set(res.version);
            this.content.set(res.contenido);
            this.lastUpdated.set(res.actualizadoEn);
            this.updatedBy.set(res.actualizadoPor);
          }
        },
        error: (err) => {
          this.saving.set(false);
          const msg =
            err.status === 403
              ? 'No tienes permisos de SuperAdmin para editar la documentación.'
              : 'Error al guardar el documento legal.';
          this.feedbackMessage.set(msg);
          this.feedbackType.set('error');
        },
      });
  }
}
