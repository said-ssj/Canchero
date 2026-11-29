import { TestBed } from '@angular/core/testing';
import { HttpClient } from '@angular/common/http';
import { vi } from 'vitest';
import { Subject, of, throwError } from 'rxjs';
import { DatabaseService } from './database.service';
import { SecureFileService } from '../services/secure-file.service';
import { environment } from '@env/environment';

const loader = DatabaseService.prototype as unknown as { cargarDatosIniciales(): Promise<void> };

describe('DatabaseService catalog lifecycle', () => {
  const configuredPreview = environment.localCatalogPreview;
  beforeEach(() => {
    environment.localCatalogPreview = false;
  });
  afterEach(() => {
    vi.restoreAllMocks();
    environment.localCatalogPreview = configuredPreview;
  });

  it('muestra borradores en vista local sin convertirlos en sedes verificadas', () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    service.sedes.set([
      { id: 1, activo: true, estadoVerificacion: 'BORRADOR' },
      { id: 2, activo: true, estadoVerificacion: 'SUSPENDIDA' },
    ]);
    service.canchas.set([1, 2].map((id) => ({ id, sede_id: id, activa: true })));
    environment.localCatalogPreview = true;
    const venues = service.getVenuesPublicos();
    expect(venues.map((v) => v.id)).toEqual(['1']);
    expect(venues[0].verificada).toBe(false);
    environment.localCatalogPreview = false;
    expect(service.getVenuesPublicos()).toEqual([]);
  });

  it('acepta un catálogo vacío confirmado sin consultar todas las canchas ni una fuente alternativa', async () => {
    const get = vi.fn().mockReturnValue(of([]));
    const direct = vi.spyOn(DatabaseService.prototype as any, 'fetchAll');
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: { get } }] });
    const service = TestBed.inject(DatabaseService);
    await service.refreshCatalogo();
    expect(service.catalogError()).toBe(false);
    expect(service.catalogLoading()).toBe(false);
    expect(service.sedes()).toEqual([]);
    expect(get.mock.calls.map((call) => call[0])).toEqual([`${environment.apiUrl}/venues`]);
    expect(direct).not.toHaveBeenCalled();
  });

  it('no usa tablas sin filtrar cuando falla la API y conserva el catálogo anterior para reintentar', async () => {
    const backend = vi
      .spyOn(DatabaseService.prototype as any, 'cargarCatalogoDesdeBackend')
      .mockResolvedValue(false);
    const direct = vi.spyOn(DatabaseService.prototype as any, 'fetchAll');
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    service.sedes.set([{ id: 54, activo: true, estadoVerificacion: 'VERIFICADA' }]);
    await service.refreshCatalogo();
    expect(service.catalogLoading()).toBe(false);
    expect(service.catalogError()).toBe(true);
    expect(service.sedes().map((sede) => sede.id)).toEqual([54]);
    expect(direct).not.toHaveBeenCalled();
    backend.mockImplementation(async () => true);
    await service.refreshCatalogo();
    expect(service.catalogError()).toBe(false);
  });

  it('no publica sedes borrador de la colección administrativa ni confía en un booleano obsoleto', () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    service.sedes.set([
      { id: 1, activo: true, estadoVerificacion: 'VERIFICADA' },
      { id: 2, activo: true, estado_verificacion: 'VERIFICADA' },
      { id: 3, activo: true, estadoVerificacion: 'BORRADOR', verificada: true },
      { id: 4, activo: true, verificada: true },
      { id: 5, activo: false, estadoVerificacion: 'VERIFICADA' },
    ]);
    service.canchas.set([1, 2, 3, 4, 5].map((id) => ({ id, sede_id: id, activa: true })));
    expect(service.getVenuesPublicos().map((venue) => venue.id)).toEqual(['1', '2']);
    expect(service.sedes()).toHaveLength(5);
  });

  it('publica una URL de imagen solo después de la inspección del servidor', async () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    let complete!: (metadata: any) => void;
    const disposePreview = vi.fn();
    const uploadFile = vi.fn().mockReturnValue({
      done: new Promise((resolve) => {
        complete = resolve;
      }),
      disposePreview,
      error: () => '',
    });
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpClient, useValue: {} },
        { provide: SecureFileService, useValue: { uploadFile } },
      ],
    });
    const service = TestBed.inject(DatabaseService);
    const file = new File(['fixture'], 'photo.png', { type: 'image/png' });
    const pending = service.uploadPublicImage(file, 'venues');
    let published = false;
    void pending.then(() => {
      published = true;
    });
    await Promise.resolve();
    expect(published).toBe(false);
    expect(uploadFile).toHaveBeenCalledWith(file, {
      context: 'PUBLIC_IMAGE',
      subType: 'venues',
      preferDirectPresigned: false,
    });
    complete({
      id: '9cb44b40-296c-4ee5-ad57-40f98effa821',
      estado: 'limpio',
      mimeType: 'image/png',
    });
    expect(await pending).toBe(
      `${environment.apiUrl}/public-images/9cb44b40-296c-4ee5-ad57-40f98effa821`,
    );
    expect(disposePreview).toHaveBeenCalledOnce();
  });

  it('no publica archivos rechazados y libera la vista previa', async () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    const disposePreview = vi.fn();
    const uploadFile = vi.fn().mockReturnValue({
      done: Promise.resolve({ estado: 'rechazado', mimeType: 'image/png' }),
      error: () => 'Rechazado por antivirus',
      disposePreview,
    });
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpClient, useValue: {} },
        { provide: SecureFileService, useValue: { uploadFile } },
      ],
    });
    const service = TestBed.inject(DatabaseService);
    await expect(service.uploadPublicImage(new File(['fixture'], 'photo.png'))).rejects.toThrow(
      'Rechazado por antivirus',
    );
    expect(disposePreview).toHaveBeenCalledOnce();
  });

  it('recovers through the API using the confirmed identity and preserves failure as an error', async () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    const post = vi.fn().mockReturnValue(
      of({
        id: '701',
        venueId: 54,
        nombre: 'Grass',
        disponible: true,
        precioHora: 50,
        precioHoraNoche: 60,
      }),
    );
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: { post } }] });
    const service = TestBed.inject(DatabaseService);
    const draft = {
      id: 601,
      sede_id: 54,
      nombre: 'Grass',
      activa: true,
      precio_hora: 50,
      precio_hora_noche: 60,
    };
    const remap = vi.spyOn(service as any, 'updateLocalCanchaId').mockImplementation(() => {});
    await service.recuperarCancha(draft);
    expect(post.mock.calls[0][0]).toMatch(/\/courts\/recover$/);
    expect(post.mock.calls[0][1]).toMatchObject({
      venueId: '54',
      precioHora: 50,
      precioHoraNoche: 60,
    });
    expect(remap).toHaveBeenCalledWith(601, 701);
    expect(service.canchas()[0].id).toBe(701);
    post.mockReturnValue(throwError(() => new Error('failed')));
    await expect(service.recuperarCancha(draft)).rejects.toThrow('failed');
    expect(service.canchas()).toHaveLength(1);
  });

  it('updates operation only after server confirmation and never writes a local success', async () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    const response = new Subject<{ id: number; disponible: boolean }>();
    const put = vi.fn().mockReturnValue(response);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: { put } }] });
    const service = TestBed.inject(DatabaseService);
    service.canchas.set([{ id: 11, sede_id: 54, nombre: 'Cancha', activa: true }]);
    const pending = service.toggleCanchaActiva(11);
    expect(service.canchas()[0].activa).toBe(true);
    expect(put.mock.calls[0][0]).toMatch(/\/courts\/11\/operation$/);
    expect(put.mock.calls[0][1]).toEqual({ disponible: false });
    response.next({ id: 11, disponible: false });
    response.complete();
    await pending;
    expect(service.canchas()[0].activa).toBe(false);
    put.mockReturnValue(throwError(() => new Error('offline')));
    await expect(service.toggleCanchaActiva(11)).rejects.toThrow('offline');
    expect(service.canchas()[0].activa).toBe(false);
    put.mockReturnValue(of({ id: 99, disponible: true }));
    await expect(service.toggleCanchaActiva(11)).rejects.toThrow('confirmo');
    expect(service.canchas()[0].activa).toBe(false);
  });

  it('el superadmin no edita "su primera sede" (sería de otro dueño): debe indicar cuál', async () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    const put = vi.fn().mockReturnValue(of({ id: 5, nombre: 'Nueva' }));
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: { put } }] });
    const service = TestBed.inject(DatabaseService);
    vi.spyOn((service as any).auth, 'currentUser').mockReturnValue({
      id: 'admin-1',
      rol: 'superadmin',
    });
    service.sedes.set([{ id: 5, nombre: 'Ajena', dueno_id: 'owner-b' }] as any);
    await expect(service.saveOrUpdateSede('admin-1', { nombre: 'X' })).rejects.toThrow('qué sede');
    expect(put).not.toHaveBeenCalled();
    await service.saveOrUpdateSede('admin-1', { id: 5, nombre: 'Nueva' });
    expect(put.mock.calls[0][0]).toMatch(/\/venues\/5$/);
  });

  it('keeps unsaved local drafts separate from the operational catalog', () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    const drafts = [{ id: 77, sede_id: 54, activa: true }];
    vi.spyOn(service as any, 'getLocalCanchas').mockReturnValue(drafts);
    expect(service.getCanchasPorSede(54)).toEqual([]);
    expect(service.getBorradoresCanchasPorSede(54)).toEqual(drafts);
    expect(service.getBorradoresCanchasPorSede(55)).toEqual([]);
  });

  it('finishes an empty load and coalesces overlapping refresh requests', async () => {
    let finish!: () => void;
    const pending = new Promise<void>((resolve) => {
      finish = resolve;
    });
    // Mock the network boundary, not the loading implementation being tested.
    const load = vi.spyOn(loader, 'cargarDatosIniciales').mockReturnValue(pending);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    const request = service.refreshCatalogo();
    expect(service.refreshCatalogo()).toBe(request);
    expect(service.catalogLoading()).toBe(true);
    expect(load).toHaveBeenCalledOnce();
    finish();
    await request;
    expect(service.catalogLoading()).toBe(false);
    expect(service.sedes()).toEqual([]);
    service.loadErrors.set(['sede']);
    await service.refreshCatalogo();
    expect(service.loadErrors()).toEqual([]);
    expect(load).toHaveBeenCalledTimes(2);
  });

  it('matches legacy owner aliases without substituting owner 1', async () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    await service.refreshCatalogo();
    const uuid = 'f2340000-0000-0000-0000-000000000001';
    const legacy = service['uuidToNumber'](uuid);
    service.sedes.set([
      { id: 10, dueno_id: legacy },
      { id: 20, dueno_id: 1 },
    ]);
    expect(service.getSedesPorDueno(uuid).map((sede) => sede.id)).toEqual([10]);
    expect(service.getSedesPorDueno('')).toEqual([]);
  });

  it('preserves the API owner UUID and excludes stale creator or numeric aliases after a transfer', () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    const own = 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa';
    const other = 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb';
    vi.spyOn((service as any).auth, 'currentUser').mockReturnValue({ id: own, rol: 'dueno' });
    const legacy = service['uuidToNumber'](own);
    const mapped = service['mapBackendVenueToSede']({ id: 54, ownerId: own, nombre: 'Mi sede' });
    expect(mapped.id_dueno).toBe(own);
    service.sedes.set([
      mapped,
      { id: 43, id_dueno: other, dueno_id: legacy, creado_por: own },
      { id: 99, creado_por: own },
    ]);
    expect(service.getSedesPorDueno(own).map((venue) => venue.id)).toEqual([54]);
  });

  it('a superadmin sees owned venues by default and global venues only after explicitly changing scope', () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    const own = 'aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa';
    vi.spyOn((service as any).auth, 'currentUser').mockReturnValue({ id: own, rol: 'superadmin' });
    service.sedes.set([
      { id: 54, id_dueno: own },
      { id: 43, id_dueno: 'bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb' },
    ]);
    expect(service.getSedesPorDueno(own).map((venue) => venue.id)).toEqual([54]);
    service.setManagementScope('all');
    expect(service.getSedesPorDueno(own).map((venue) => venue.id)).toEqual([54, 43]);
    service.setManagementScope('owned');
    expect(service.getSedesPorDueno(own).map((venue) => venue.id)).toEqual([54]);
  });

  it('an owner cannot turn on the global admin view', () => {
    vi.spyOn(loader, 'cargarDatosIniciales').mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: HttpClient, useValue: {} }] });
    const service = TestBed.inject(DatabaseService);
    vi.spyOn((service as any).auth, 'currentUser').mockReturnValue({ id: 'owner-a', rol: 'dueno' });
    service.setManagementScope('all');
    expect(service.managementScope()).toBe('owned');
  });
});
