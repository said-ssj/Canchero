import { CommonModule } from '@angular/common';
import {
  Component,
  EventEmitter,
  Input,
  OnDestroy,
  Output,
  computed,
  inject,
  signal,
} from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatCardModule } from '@angular/material/card';
import { MatChipsModule } from '@angular/material/chips';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import {
  ALLOWED_FILE_EXTENSIONS,
  MAX_FILES_BY_CONTEXT,
  SecureFileContext,
  SecureFileMetadata,
  SecureFileService,
  SecureUploadHandle,
} from '@core/services/secure-file.service';

@Component({
  selector: 'app-secure-file-uploader',
  standalone: true,
  imports: [
    CommonModule,
    MatButtonModule,
    MatCardModule,
    MatChipsModule,
    MatIconModule,
    MatProgressBarModule,
    MatTooltipModule,
  ],
  templateUrl: './secure-file-uploader.html',
  styleUrl: './secure-file-uploader.css',
})
export class SecureFileUploaderComponent implements OnDestroy {
  private readonly fileService = inject(SecureFileService);

  @Input({ required: true }) context!: SecureFileContext;
  @Input() resourceId: string | null = null;
  @Input() subType: string | null = null;
  @Input() label = 'Adjuntar archivos seguros';
  @Input() helperText = 'JPG, PNG o WebP hasta 5 MB · PDF o DOCX hasta 10 MB';
  @Input() disabled = false;

  @Output() filesChanged = new EventEmitter<SecureFileMetadata[]>();
  @Output() uploadCompleted = new EventEmitter<SecureFileMetadata>();

  readonly acceptAttr = ALLOWED_FILE_EXTENSIONS.map((ext) => `.${ext}`).join(',');
  readonly uploads = signal<SecureUploadHandle[]>([]);
  readonly dragActive = signal(false);
  readonly limitWarning = signal<string | null>(null);

  readonly maxFiles = computed(() => MAX_FILES_BY_CONTEXT[this.context] ?? 5);
  readonly completedFiles = computed(() =>
    this.uploads()
      .map((u) => u.result())
      .filter((item): item is SecureFileMetadata => item !== null && item.estado === 'limpio'),
  );
  readonly activeCount = computed(
    () =>
      this.uploads().filter((u) => {
        const s = u.status();
        return s === 'validating' || s === 'uploading' || s === 'scanning' || s === 'clean';
      }).length,
  );
  readonly canAddMore = computed(() => !this.disabled && this.activeCount() < this.maxFiles());

  ngOnDestroy(): void {
    for (const item of this.uploads()) {
      item.disposePreview();
    }
  }

  onFilesSelected(input: HTMLInputElement): void {
    const list = input.files;
    if (list && list.length > 0) {
      this.enqueueFiles(Array.from(list));
    }
    input.value = '';
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    if (this.canAddMore()) {
      this.dragActive.set(true);
    }
  }

  onDragLeave(): void {
    this.dragActive.set(false);
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    this.dragActive.set(false);
    if (!this.canAddMore()) return;
    const dropped = event.dataTransfer?.files;
    if (dropped && dropped.length > 0) {
      this.enqueueFiles(Array.from(dropped));
    }
  }

  async cancelUpload(handle: SecureUploadHandle): Promise<void> {
    await handle.cancel();
    this.emitCleanFiles();
  }

  async removeItem(handle: SecureUploadHandle): Promise<void> {
    const clean = handle.result();
    if (clean && clean.estado === 'limpio' && !clean.sensitive) {
      try {
        await new Promise<void>((resolve) => {
          this.fileService.deleteFile(clean.id).subscribe({
            next: () => resolve(),
            error: () => resolve(),
          });
        });
      } catch {
        // continuar limpieza visual local
      }
    }
    handle.disposePreview();
    this.uploads.update((items) => items.filter((i) => i.id !== handle.id));
    this.limitWarning.set(null);
    this.emitCleanFiles();
  }

  formatBytes(bytes: number): string {
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  }

  statusLabel(handle: SecureUploadHandle): string {
    switch (handle.status()) {
      case 'validating':
        return 'Validando';
      case 'uploading':
        return `Subiendo ${handle.progress()}%`;
      case 'scanning':
        return 'Escaneando seguridad…';
      case 'clean':
        return 'Limpio';
      case 'rejected':
        return 'Rechazado';
      case 'cancelled':
        return 'Cancelado';
      case 'error':
        return 'Error';
    }
  }

  private enqueueFiles(incoming: File[]): void {
    this.limitWarning.set(null);
    const availableSlots = this.maxFiles() - this.activeCount();
    if (availableSlots <= 0) {
      this.limitWarning.set(`Ya alcanzaste el máximo de ${this.maxFiles()} archivos.`);
      return;
    }

    const acceptedBatch = incoming.slice(0, availableSlots);
    if (incoming.length > availableSlots) {
      this.limitWarning.set(
        `Solo se agregaron ${acceptedBatch.length} archivo(s) por el límite de ${this.maxFiles()}.`,
      );
    }

    const created: SecureUploadHandle[] = [];
    for (const file of acceptedBatch) {
      const handle = this.fileService.uploadFile(file, {
        context: this.context,
        resourceId: this.resourceId,
        subType: this.subType,
      });
      created.push(handle);
      void handle.done.then((meta) => {
        if (meta && meta.estado === 'limpio') {
          this.uploadCompleted.emit(meta);
        }
        this.emitCleanFiles();
      });
    }

    this.uploads.update((items) => [...items, ...created]);
  }

  private emitCleanFiles(): void {
    this.filesChanged.emit(this.completedFiles());
  }
}
