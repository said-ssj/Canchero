import {
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { AdminContext } from '../admin-context.service';
import { AdminVenueRequired } from '../components/venue-required/venue-required';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatIconModule } from '@angular/material/icon';
import { MatSelectModule } from '@angular/material/select';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatTableModule } from '@angular/material/table';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatDatepickerModule } from '@angular/material/datepicker';
import { MatNativeDateModule } from '@angular/material/core';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatMenuModule } from '@angular/material/menu';
import { applyDateMaskToInput, isoToLocalDate, localDateToIso } from '@shared/utils/date-mask.util';
import {
  buildStructuredCsv,
  csvInt,
  csvMoney,
  csvPercent,
  csvText,
  downloadCsvFile,
  formatIsoDatePE,
  formatLimaDateTime,
  slugifyFilenamePart,
  type CsvDialect,
  type StructuredCsvTable,
} from '@shared/utils/csv-export.util';
import { DatabaseService } from '@core/supabase/database.service';
import { AuthService } from '@core/auth/auth.service';
import { PosService } from '@core/services/pos.service';
import { PurchaseService } from '@core/services/purchase.service';
import { CajaService } from '@core/services/caja.service';
import { CreditService } from '@core/services/credit.service';
import type { Venue } from '@shared/models/venue.model';
import { limaDate, addCalendarDays } from '../reservas/admin-reservas.utils';
import type {
  FacturableRow,
  CanalPagoItem,
  FiltroFacturablesTab,
  ColumnasVisibilidad,
} from './admin-finanzas.models';

@Component({
  standalone: true,
  selector: 'app-admin-finanzas',
  imports: [
    AdminVenueRequired,
    CommonModule,
    FormsModule,
    RouterLink,
    MatButtonModule,
    MatCheckboxModule,
    MatIconModule,
    MatSelectModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressSpinnerModule,
    MatTableModule,
    MatPaginatorModule,
    MatDatepickerModule,
    MatNativeDateModule,
    MatMenuModule,
    MatTooltipModule,
  ],
  templateUrl: './admin-finanzas.html',
  styleUrl: './admin-finanzas.css',
})
export class AdminFinanzas {
  private readonly context = inject(AdminContext);
  protected readonly db = inject(DatabaseService);
  protected readonly auth = inject(AuthService);
  protected readonly router = inject(Router, { optional: true });
  protected readonly posService = inject(PosService, { optional: true });
  protected readonly purchaseService = inject(PurchaseService, { optional: true });
  protected readonly cashService = inject(CajaService, { optional: true });
  protected readonly creditService = inject(CreditService, { optional: true });

  irAConfiguracion(): void {
    this.navigateConfig.emit();
    if (this.router) {
      void this.router.navigate(['/admin/configuracion'])?.catch(() => {});
    }
  }

  // Inputs del componente contenedor
  readonly duenoIdInput = input<string | number | null | undefined>(undefined, {
    alias: 'duenoId',
  });
  readonly duenoId = computed(() =>
    this.duenoIdInput() !== undefined ? this.duenoIdInput()! : this.context.ownerId(),
  );
  readonly venueIdInput = input<number | null | undefined>(undefined, { alias: 'venueId' });
  readonly venueId = computed(() =>
    this.venueIdInput() !== undefined ? this.venueIdInput()! : (this.context.venue()?.id ?? null),
  );
  readonly venueNameInput = input<string | undefined>(undefined, { alias: 'venueName' });
  readonly venueName = computed(() =>
    this.venueNameInput() !== undefined
      ? this.venueNameInput()!
      : (this.context.venue()?.nombre ?? 'Sin sede seleccionada'),
  );
  readonly adminNameInput = input<string | undefined>(undefined, { alias: 'adminName' });
  readonly adminName = computed(() =>
    this.adminNameInput() !== undefined
      ? this.adminNameInput()!
      : (this.auth.currentUser()?.nombre ?? ''),
  );
  readonly loadingInput = input<boolean | undefined>(undefined, { alias: 'loading' });
  readonly loading = computed(() =>
    this.loadingInput() !== undefined ? this.loadingInput()! : this.context.loading(),
  );
  readonly errorInput = input<string | undefined>(undefined, { alias: 'error' });
  readonly error = computed(() =>
    this.errorInput() !== undefined ? this.errorInput()! : this.context.error(),
  );

  // Outputs hacia el contenedor
  readonly notice = output<string>();
  readonly navigateConfig = output<void>();

  // Identificación del propietario
  protected readonly currentDuenoId = computed(() => {
    const explicit = this.duenoId();
    if (explicit !== null && explicit !== undefined) return explicit;
    return this.auth.currentUser()?.id ?? '';
  });

  // Sedes y Canchas del propietario
  protected readonly sedes = computed<Venue[]>(() =>
    this.db.getSedesPorDueno(this.currentDuenoId()),
  );
  protected readonly canchas = computed(() => this.db.getCanchasPorDueno(this.currentDuenoId()));
  protected readonly canchasFiltradasPorSede = computed(() => {
    const vId = this.venueId();
    if (!vId) return [];
    return this.canchas().filter((c) => Number(c.sede_id ?? c.id_sede) === Number(vId));
  });

  // Período contable
  protected readonly customRange = signal<{ from: string; to: string } | null>(null);
  protected readonly periodError = signal('');
  protected readonly periodoTag = signal<string>('Todos');
  protected readonly periodoActual = signal<string>('Todo el historial');
  protected readonly periodoRango = computed(() => {
    const today = limaDate();
    const date = new Date(today + 'T12:00:00Z');
    const mode = this.periodoTag();
    if (mode === 'Personalizado') return this.customRange();
    if (mode === 'Semanal') {
      const from = addCalendarDays(today, -((date.getUTCDay() + 6) % 7));
      return { from, to: addCalendarDays(from, 6) };
    }
    if (mode === 'Mensual' || mode === 'Mes Anterior') {
      const offset = mode === 'Mes Anterior' ? -1 : 0;
      const from = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + offset, 1));
      const to = new Date(Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + offset + 1, 0));
      return { from: from.toISOString().slice(0, 10), to: to.toISOString().slice(0, 10) };
    }
    return null;
  });

  // Filtros y Búsqueda de Facturables
  protected readonly facturablesTab = signal<FiltroFacturablesTab>('all');
  protected readonly facturablesSearch = signal<string>('');
  protected readonly selectedCanchaFilter = signal<string>('all');
  protected readonly paginaActualFacturables = signal<number>(1);
  protected readonly pageSizeFacturables = 10;
  protected readonly pageSizeFacturablesSignal = signal<number>(10);

  // Estado de modales y periodos (finanzas.html)
  protected readonly detalleModalOpen = signal<boolean>(false);
  protected readonly detalleFacturable = signal<FacturableRow | null>(null);
  protected readonly columnasModalOpen = signal<boolean>(false);
  protected readonly reembolsoModalOpen = signal<boolean>(false);
  protected readonly reembolsoImporte = signal<number>(0);
  protected readonly reembolsoMotivo = signal<string>('');
  protected readonly reembolsoCondicionStock = signal<boolean>(false);
  protected readonly desgloseGeneralModalOpen = signal<boolean>(false);
  protected readonly fechaDesde = signal<string>(limaDate().slice(0, 8) + '01');
  protected readonly fechaHasta = signal<string>(limaDate());
  protected readonly fechaDesdeDate = computed(() => isoToLocalDate(this.fechaDesde()));
  protected readonly fechaHastaDate = computed(() => isoToLocalDate(this.fechaHasta()));

  protected onDateInputMask(event: Event, targetSignal: typeof this.fechaDesde): void {
    const { iso } = applyDateMaskToInput(event);
    if (iso) targetSignal.set(iso);
  }

  protected onDatePicked(date: Date | null, targetSignal: typeof this.fechaDesde): void {
    const iso = localDateToIso(date);
    if (iso) targetSignal.set(iso);
  }

  constructor() {
    effect(() => {
      const vId = this.venueId();
      this.detalleModalOpen.set(false);
      this.detalleFacturable.set(null);
      this.reembolsoModalOpen.set(false);
      this.desgloseGeneralModalOpen.set(false);
      this.selectedCanchaFilter.set('all');
      this.paginaActualFacturables.set(1);
      if (vId) {
        untracked(() => {
          this.purchaseService?.loadPurchases?.(vId)?.catch(() => {});
          this.creditService?.cargarCuentas?.(vId)?.catch(() => {});
        });
      }
    });
  }

  protected readonly columnas = signal<ColumnasVisibilidad>({
    codigo: true,
    fecha: true,
    cancha: true,
    servicio: true,
    metodo: true,
    monto: true,
    comision: true,
    neto: true,
    liquidado: true,
  });

  protected readonly displayedColumnsFacturables = computed<string[]>(() => {
    const cols = this.columnas();
    const list: string[] = [];
    if (cols.codigo) list.push('codigo');
    if (cols.cancha) list.push('cancha');
    if (cols.metodo) list.push('metodo');
    if (cols.monto) list.push('monto');
    if (cols.comision) list.push('comision');
    if (cols.neto) list.push('neto');
    if (cols.liquidado) list.push('liquidado');
    list.push('acciones');
    return list;
  });

  // Lista unificada de cobros/facturables
  protected readonly facturables = computed<FacturableRow[]>(() => {
    const canchas = this.canchasFiltradasPorSede();
    const canchaMap = new Map(canchas.map((c) => [c.id, c]));
    const reservas = this.db.reservas();

    return this.db
      .getPagosPorDueno(this.currentDuenoId())
      .filter((pago) => {
        const reserva = reservas.find((r) => r.id === pago.reserva_id);
        if (!reserva) return false;
        // Si hay sede activa, aislar exclusivamente a sus canchas
        if (!canchaMap.has(reserva.cancha_id)) return false;
        const range = this.periodoRango();
        const date = String(pago.fecha_pago ?? '').slice(0, 10);
        if (range && (date < range.from || date > range.to)) return false;
        return true;
      })
      .map((pago) => {
        const reserva = reservas.find((r) => r.id === pago.reserva_id);
        const cancha = canchaMap.get(reserva?.cancha_id ?? -1);
        const monto = Number(pago.monto) || 0;
        // Utilizar el importe de comisión persistido, sin asumir una tarifa.
        const comision = Number(pago.comision_plataforma ?? 0);
        const neto = Math.round((monto - comision) * 100) / 100;
        const metodo = pago.metodo_pago || 'Sin registrar';

        return {
          codigo: reserva?.codigo_pase ?? `#CAN-${pago.id.toString().padStart(4, '0')}`,
          codigoCorto: (reserva?.codigo_pase ?? `CAN-${pago.id}`).replace('#', ''),
          fechaLabel: reserva?.fecha
            ? `${reserva.fecha}, ${reserva.hora_inicio || 'Hora sin registrar'}`
            : `${pago.fecha_pago || 'Fecha sin registrar'}, ${pago.hora_pago || 'Hora sin registrar'}`,
          fechaIso: String(reserva?.fecha || pago.fecha_pago || '').slice(0, 10),
          horario: reserva?.hora_inicio
            ? `${reserva.hora_inicio}${reserva.hora_fin ? ` - ${reserva.hora_fin}` : ''}`
            : String(pago.hora_pago || ''),
          canchaNombre: cancha?.nombre || 'Cancha sin registrar',
          servicio: reserva?.hora_inicio
            ? `Alquiler ${reserva.hora_inicio} - ${reserva.hora_fin}`
            : 'Alquiler de cancha',
          metodo,
          metodoIcon:
            metodo.toLowerCase().includes('yape') || metodo.toLowerCase().includes('plin')
              ? 'phone_android'
              : metodo.toLowerCase().includes('efectivo')
                ? 'payments'
                : 'credit_card',
          monto,
          comision,
          neto,
          liquidado: pago.estado_liquidacion === 'transferido',
        };
      })
      .sort((a, b) => (b.codigo < a.codigo ? -1 : b.codigo > a.codigo ? 1 : 0));
  });

  // Métricas calculadas a partir de los importes registrados.
  protected readonly metricas = computed(() => {
    const rows = this.facturables();
    const ingresoBruto = Math.round(rows.reduce((acc, f) => acc + f.monto, 0) * 100) / 100;
    const comisionApp = Math.round(rows.reduce((acc, f) => acc + f.comision, 0) * 100) / 100;
    const ingresoNeto = Math.round(rows.reduce((acc, f) => acc + f.neto, 0) * 100) / 100;
    const totalLiquidado =
      Math.round(rows.filter((f) => f.liquidado).reduce((acc, f) => acc + f.neto, 0) * 100) / 100;
    const liquidacionesPendientes = rows.filter((f) => !f.liquidado).length;

    return {
      ingresoBruto,
      comisionApp,
      ingresoNeto,
      totalLiquidado,
      liquidacionesPendientes,
    };
  });

  // Ventas de Productos / Cantina (POS)
  protected readonly ventasProductos = computed(() => {
    const vId = this.venueId();
    const ventas = (
      typeof this.posService?.ventas === 'function' ? this.posService.ventas() : []
    ).filter((v) => this.inPeriod(v.fecha));
    if (!vId) return ventas.filter((v) => v.estado === 'completada');
    return ventas.filter(
      (v) => v.estado === 'completada' && (v.sedeId ? Number(v.sedeId) === Number(vId) : true),
    );
  });

  protected readonly totalVentasProductos = computed(() => {
    const sum = this.ventasProductos().reduce((acc, v) => acc + (v.total || 0), 0);
    return Math.round(sum * 100) / 100;
  });

  // Compras de Mercadería a Proveedores
  protected readonly comprasMercaderia = computed(() => {
    const vId = this.venueId();
    const compras = (
      typeof this.purchaseService?.purchases === 'function' ? this.purchaseService.purchases() : []
    ).filter((c) => this.inPeriod(c.fechaRecepcion ?? c.fechaEmision));
    if (!vId) return compras.filter((c) => c.estado === 'RECIBIDA');
    return compras.filter(
      (c) => c.estado === 'RECIBIDA' && (c.sedeId ? Number(c.sedeId) === Number(vId) : true),
    );
  });

  protected readonly totalComprasMercaderia = computed(() => {
    const sum = this.comprasMercaderia().reduce((acc, c) => acc + (c.total || 0), 0);
    return Math.round(sum * 100) / 100;
  });

  // Egresos Operativos de Caja
  protected readonly egresosOperativosCaja = computed(() => {
    const movs =
      typeof this.cashService?.movimientos === 'function' ? this.cashService.movimientos() : [];
    const sum = movs
      .filter(
        (m) =>
          (String(m.tipo).toLowerCase() === 'egreso' || (m as any).tipo === 2) &&
          this.inPeriod(this.cashService?.sesionActiva?.()?.fechaApertura),
      )
      .reduce((acc, m) => acc + (m.monto || 0), 0);
    return Math.round(sum * 100) / 100;
  });

  // Total Abonos de Créditos y Fiados
  protected readonly totalAbonosCreditos = computed(() => {
    const accounts = this.creditService?.cuentas?.() ?? [];
    return (
      Math.round(
        accounts
          .filter((c) => Number(c.sedeId) === Number(this.venueId()))
          .flatMap((c) => c.abonos ?? [])
          .filter((a) => this.inPeriod(a.fecha))
          .reduce((n, a) => n + a.monto, 0) * 100,
      ) / 100
    );
  });

  // Finanzas Consolidadas & Utilidad Neta
  protected readonly utilidadConsolidada = computed(() => {
    const alquileresBruto = this.metricas().ingresoBruto;
    const comisionAlquileres = this.metricas().comisionApp;
    const alquileresNeto = this.metricas().ingresoNeto;
    const cantinaBruto = this.totalVentasProductos(); // 100% para el dueño
    const abonosCredito = this.totalAbonosCreditos();
    const compras = this.totalComprasMercaderia();
    const egresosCaja = this.egresosOperativosCaja();

    const ingresosTotales =
      Math.round((alquileresBruto + cantinaBruto + abonosCredito) * 100) / 100;
    const costosGastosTotales =
      Math.round((compras + egresosCaja + comisionAlquileres) * 100) / 100;
    const utilidadNeta = Math.round((ingresosTotales - costosGastosTotales) * 100) / 100;
    const margenPorcentaje =
      ingresosTotales > 0 ? Math.round((utilidadNeta / ingresosTotales) * 1000) / 10 : 0;

    return {
      alquileresBruto,
      alquileresNeto,
      comisionAlquileres,
      cantinaBruto,
      abonosCredito,
      compras,
      egresosCaja,
      ingresosTotales,
      costosGastosTotales,
      utilidadNeta,
      margenPorcentaje,
    };
  });

  // Proyección de cierre y cálculo de metas
  protected readonly proyeccionMensual = computed(
    () => Math.round(this.metricas().ingresoBruto * 1.2 * 100) / 100,
  );

  protected readonly metaMensual = computed(() => {
    const meta = 20000;
    const actual = this.metricas().ingresoBruto;
    const porcentaje = meta > 0 ? Math.min(100, Math.round((actual / meta) * 100)) : 0;
    const restante = Math.max(0, Math.round((meta - actual) * 100) / 100);
    return { meta, actual, porcentaje, restante };
  });

  // Próxima fecha de corte y liquidación (siguiente lunes)
  protected readonly proximaLiquidacionLabel = computed(() => {
    const hoy = new Date();
    const diasHastaLunes = (1 + 7 - hoy.getDay()) % 7 || 7;
    const prox = new Date(hoy);
    prox.setDate(hoy.getDate() + diasHastaLunes);
    const fecha = prox.toLocaleDateString('es-PE', {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      year: 'numeric',
    });
    return fecha.charAt(0).toUpperCase() + fecha.slice(1);
  });

  // Canales de pago utilizados
  protected readonly canalesPago = computed<CanalPagoItem[]>(() => {
    const rows = this.facturables();
    const total = rows.reduce((acc, f) => acc + f.monto, 0);
    if (total <= 0) return [];
    const amounts = new Map<string, number>();
    for (const row of rows) {
      const method = row.metodo.toLowerCase();
      const name =
        method.includes('yape') || method.includes('plin')
          ? 'Billeteras Móviles (Yape / Plin)'
          : method.includes('tarjeta')
            ? 'Tarjetas Débito / Crédito'
            : method.includes('efectivo')
              ? 'Efectivo en Recepción'
              : row.metodo;
      amounts.set(name, (amounts.get(name) || 0) + row.monto);
    }
    const colors = [
      'var(--color-brand-green)',
      'var(--color-brand-orange)',
      'var(--color-ink-600)',
    ];
    return [...amounts].map(([nombre, monto], index) => ({
      nombre,
      monto,
      porcentaje: Math.round((monto / total) * 100),
      color: colors[index % colors.length],
    }));
  });

  // Filtro de facturables
  protected readonly facturablesFiltrados = computed<FacturableRow[]>(() => {
    const tab = this.facturablesTab();
    const query = this.facturablesSearch().trim().toLowerCase();
    const canchaFilter = this.selectedCanchaFilter();

    return this.facturables().filter((f) => {
      if (tab === 'pendiente' && f.liquidado) return false;
      if (tab === 'liquidado' && !f.liquidado) return false;
      if (canchaFilter !== 'all' && f.canchaNombre !== canchaFilter) return false;
      if (query) {
        const match =
          f.codigo.toLowerCase().includes(query) ||
          f.canchaNombre.toLowerCase().includes(query) ||
          f.servicio.toLowerCase().includes(query) ||
          f.metodo.toLowerCase().includes(query);
        if (!match) return false;
      }
      return true;
    });
  });

  // Conteos para tabs
  protected readonly facturablesPendientesCount = computed(
    () => this.facturables().filter((f) => !f.liquidado).length,
  );
  protected readonly facturablesLiquidadosCount = computed(
    () => this.facturables().filter((f) => f.liquidado).length,
  );

  // Paginación
  protected readonly totalPaginasFacturables = computed(() =>
    Math.max(1, Math.ceil(this.facturablesFiltrados().length / this.pageSizeFacturablesSignal())),
  );

  protected readonly paginasFacturablesArray = computed(() =>
    Array.from({ length: this.totalPaginasFacturables() }, (_, i) => i + 1),
  );

  protected readonly paginatedFacturables = computed(() => {
    const page = this.paginaActualFacturables();
    const size = this.pageSizeFacturablesSignal();
    const start = (page - 1) * size;
    return this.facturablesFiltrados().slice(start, start + size);
  });

  protected onFacturablesPage(event: PageEvent): void {
    this.pageSizeFacturablesSignal.set(event.pageSize);
    this.paginaActualFacturables.set(event.pageIndex + 1);
  }

  // ===== ACCIONES =====

  protected seleccionarPeriodoFinanzas(rango: string, etiqueta: string, tag: string): void {
    this.periodoTag.set(tag);
    const range = this.periodoRango();
    this.periodoActual.set(range ? range.from + ' - ' + range.to : 'Todo el historial');
    this.paginaActualFacturables.set(1);
    this.notice.emit(`Período financiero seleccionado: ${etiqueta}`);
  }

  protected buscarFacturables(valor: string): void {
    this.facturablesSearch.set(valor ?? '');
    this.paginaActualFacturables.set(1);
  }

  protected filtrarFacturables(estado: FiltroFacturablesTab): void {
    this.facturablesTab.set(estado);
    this.paginaActualFacturables.set(1);
  }

  protected filtrarFacturablesPorCancha(valor: string): void {
    this.selectedCanchaFilter.set(valor);
    this.paginaActualFacturables.set(1);
    if (valor !== 'all') {
      this.notice.emit(`Filtro de cobros por cancha: ${valor}`);
    }
  }

  protected irAPaginaFacturables(pagina: number): void {
    this.paginaActualFacturables.set(pagina);
  }

  protected solicitarAdelantoLiquidacion(): void {
    this.notice.emit('La solicitud de adelantos de liquidacion aun no esta disponible.');
  }

  protected consultarPeriodo(): void {
    const from = this.fechaDesde(),
      to = this.fechaHasta();
    if (!isoToLocalDate(from) || !isoToLocalDate(to) || from > to) {
      this.periodError.set('Selecciona un rango válido: Desde debe ser anterior o igual a Hasta.');
      return;
    }
    this.periodError.set('');
    this.customRange.set({ from, to });
    this.periodoTag.set('Personalizado');
    this.periodoActual.set(`${from} - ${to}`);
    this.paginaActualFacturables.set(1);
  }
  private inPeriod(value: string | null | undefined): boolean {
    const range = this.periodoRango();
    if (!range) return true;
    const date = String(value ?? '').slice(0, 10);
    return !!date && date >= range.from && date <= range.to;
  }

  protected abrirRevisionDevolucion(): void {
    this.reembolsoModalOpen.set(true);
  }

  protected cerrarRevisionDevolucion(): void {
    this.reembolsoModalOpen.set(false);
  }

  protected autorizarDevolucion(): void {
    this.notice.emit('La devolución requiere autorización bancaria directa.');
    this.reembolsoModalOpen.set(false);
  }

  protected abrirDesgloseGeneral(): void {
    this.desgloseGeneralModalOpen.set(true);
  }

  protected cerrarDesgloseGeneral(): void {
    this.desgloseGeneralModalOpen.set(false);
  }

  protected exportarReporteFinanciero(dialect: CsvDialect = 'comma'): void {
    const filtered = this.facturablesFiltrados();
    if (filtered.length === 0) {
      this.notice.emit('No hay cobros para exportar en el filtro seleccionado');
      return;
    }

    const sorted = [...filtered].sort((a, b) => {
      const ka = `${a.fechaIso || ''}_${a.horario || ''}_${a.codigoCorto}`;
      const kb = `${b.fechaIso || ''}_${b.horario || ''}_${b.codigoCorto}`;
      return ka.localeCompare(kb);
    });

    const round2 = (n: number) => Math.round(n * 100) / 100;
    const totalBruto = round2(sorted.reduce((acc, f) => acc + f.monto, 0));
    const totalComision = round2(sorted.reduce((acc, f) => acc + f.comision, 0));
    const totalNeto = round2(sorted.reduce((acc, f) => acc + f.neto, 0));
    const liquidados = sorted.filter((f) => f.liquidado);
    const pendientes = sorted.filter((f) => !f.liquidado);
    const totalLiquidado = round2(liquidados.reduce((acc, f) => acc + f.neto, 0));
    const totalPendiente = round2(pendientes.reduce((acc, f) => acc + f.neto, 0));

    const methodMap = new Map<string, { count: number; monto: number }>();
    for (const row of sorted) {
      const current = methodMap.get(row.metodo) ?? { count: 0, monto: 0 };
      methodMap.set(row.metodo, {
        count: current.count + 1,
        monto: round2(current.monto + row.monto),
      });
    }
    const methodRows = [...methodMap.entries()]
      .sort((a, b) => b[1].monto - a[1].monto)
      .map(([metodo, info]) => [
        csvText(metodo),
        csvInt(info.count),
        csvMoney(info.monto),
        csvPercent(totalBruto > 0 ? (info.monto / totalBruto) * 100 : 0),
      ]);

    const tabLabel =
      this.facturablesTab() === 'liquidado'
        ? 'Solo liquidados'
        : this.facturablesTab() === 'pendiente'
          ? 'Solo pendientes'
          : 'Todos';
    const canchaLabel =
      this.selectedCanchaFilter() === 'all' ? 'Todas las canchas' : this.selectedCanchaFilter();
    const searchLabel = this.facturablesSearch().trim();

    const sections: StructuredCsvTable[] = [
      {
        title: 'RESUMEN DEL REPORTE EXPORTADO',
        headers: ['Indicador', 'Monto (S/)', 'Detalle'],
        rows: [
          ['Ingreso bruto por reservas', csvMoney(totalBruto), `${sorted.length} cobros`],
          [
            'Comisión plataforma registrada',
            csvMoney(totalComision),
            totalComision > 0 ? 'Importes registrados por reserva' : 'Sin comisión registrada',
          ],
          ['Ingreso neto de la sede', csvMoney(totalNeto), 'Bruto menos comisión registrada'],
          [
            'Monto ya liquidado',
            csvMoney(totalLiquidado),
            `${liquidados.length} cobros transferidos`,
          ],
          [
            'Monto pendiente de liquidación',
            csvMoney(totalPendiente),
            `${pendientes.length} cobros pendientes`,
          ],
        ],
      },
      {
        title: 'DESGLOSE POR MÉTODO DE PAGO',
        headers: ['Método de pago', 'Cobros', 'Monto bruto (S/)', 'Participación (%)'],
        rows: methodRows,
        footer: ['TOTAL', csvInt(sorted.length), csvMoney(totalBruto), csvPercent(100)],
      },
    ];

    const hasConsolidadoExtra =
      this.ventasProductos().length > 0 ||
      this.comprasMercaderia().length > 0 ||
      this.egresosOperativosCaja() > 0 ||
      this.totalAbonosCreditos() > 0;
    if (hasConsolidadoExtra) {
      const uc = this.utilidadConsolidada();
      sections.push({
        title: 'BALANCE CONSOLIDADO DE LA SEDE (PERÍODO)',
        headers: ['Concepto', 'Monto (S/)', 'Detalle'],
        rows: [
          ['Alquileres de canchas (bruto)', csvMoney(uc.alquileresBruto), 'Período seleccionado'],
          [
            'Ventas de cantina / POS',
            csvMoney(uc.cantinaBruto),
            `${this.ventasProductos().length} ventas`,
          ],
          ['Abonos de créditos y fiados', csvMoney(uc.abonosCredito), 'Cobros de cuentas'],
          [
            'Compras de mercadería',
            csvMoney(-uc.compras),
            `${this.comprasMercaderia().length} recepciones`,
          ],
          ['Egresos operativos de caja', csvMoney(-uc.egresosCaja), 'Movimientos de caja'],
          ['Comisión plataforma', csvMoney(-uc.comisionAlquileres), 'Comisiones registradas'],
        ],
        footer: [
          'UTILIDAD NETA CONSOLIDADA',
          csvMoney(uc.utilidadNeta),
          `Margen ${uc.margenPorcentaje}%`,
        ],
      });
    }

    sections.push({
      title: 'DETALLE DE COBROS',
      headers: [
        'N°',
        'Código de reserva',
        'Fecha',
        'Horario',
        'Cancha',
        'Servicio',
        'Método de pago',
        'Monto bruto (S/)',
        'Comisión plataforma (S/)',
        'Neto sede (S/)',
        'Estado de liquidación',
      ],
      rows: sorted.map((f, index) => [
        csvInt(index + 1),
        csvText(f.codigoCorto),
        formatIsoDatePE(f.fechaIso || f.fechaLabel),
        csvText(f.horario || ''),
        csvText(f.canchaNombre),
        csvText(f.servicio),
        csvText(f.metodo),
        csvMoney(f.monto),
        csvMoney(f.comision),
        csvMoney(f.neto),
        f.liquidado ? 'Liquidado' : 'Pendiente de corte',
      ]),
      footer: [
        '',
        'TOTALES',
        '',
        '',
        '',
        '',
        csvInt(sorted.length),
        csvMoney(totalBruto),
        csvMoney(totalComision),
        csvMoney(totalNeto),
        '',
      ],
    });

    const csvContent = buildStructuredCsv(
      {
        title: 'CANCHERO · REPORTE FINANCIERO DE SEDE',
        metadata: [
          ['Sede', this.venueName()],
          ['Período', `${this.periodoActual()} (${this.periodoTag()})`],
          [
            'Filtros aplicados',
            `Estado: ${tabLabel} · Cancha: ${canchaLabel}${searchLabel ? ` · Búsqueda: "${searchLabel}"` : ''}`,
          ],
          ['Moneda', 'Soles peruanos (PEN - S/)'],
          ['Generado el', formatLimaDateTime()],
          ['Total de cobros exportados', String(sorted.length)],
        ],
        sections,
      },
      dialect,
    );

    const filename = `canchero-finanzas-${slugifyFilenamePart(this.venueName())}-${slugifyFilenamePart(this.periodoTag())}-${limaDate()}.csv`;
    downloadCsvFile(csvContent, filename);

    this.notice.emit(`Reporte financiero exportado (${sorted.length} registros)`);
  }

  protected verDetalleFacturable(codigo: string): void {
    const item = this.facturables().find((f) => f.codigo === codigo);
    if (item) {
      this.detalleFacturable.set(item);
      this.detalleModalOpen.set(true);
    } else {
      this.notice.emit(`No se encontró detalle para ${codigo}`);
    }
  }

  protected cerrarDetalleModal(): void {
    this.detalleModalOpen.set(false);
    this.detalleFacturable.set(null);
  }

  protected descargarComprobante(codigo: string): void {
    const item = this.facturables().find((f) => f.codigo === codigo || f.codigoCorto === codigo);
    const monto = item ? item.monto.toFixed(2) : '0.00';
    const comision = item ? item.comision.toFixed(2) : '0.00';
    const neto = item ? item.neto.toFixed(2) : '0.00';
    const fecha = item ? item.fechaLabel : new Date().toLocaleDateString('es-PE');
    const cancha = item ? item.canchaNombre : 'Cancha';

    const contenido = [
      '====================================================',
      '           CANCHERO.PE - COMPROBANTE DE COBRO      ',
      '====================================================',
      `Código de Reserva:  ${codigo}`,
      `Fecha y Horario:    ${fecha}`,
      `Sede / Cancha:      ${cancha}`,
      `Método de Pago:     ${item?.metodo ?? 'Electrónico'}`,
      '----------------------------------------------------',
      `Alquiler Bruto:     S/ ${monto}`,
      `Comisión Canchero: - S/ ${comision}`,
      `Neto al Dueño:      S/ ${neto}`,
      '----------------------------------------------------',
      `Estado Liquidación: ${item?.liquidado ? 'LIQUIDADO' : 'PENDIENTE DE CORTE'}`,
      '====================================================',
      'Documento informativo para control interno de la sede.',
    ].join('\n');

    const blob = new Blob([contenido], { type: 'text/plain;charset=utf-8;' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `comprobante-${codigo.replace('#', '')}.txt`;
    a.click();
    URL.revokeObjectURL(url);

    this.notice.emit(`Comprobante ${codigo} descargado con éxito`);
  }

  protected abrirColumnasAvanzadas(): void {
    this.columnasModalOpen.set(true);
  }

  protected cerrarColumnasAvanzadas(): void {
    this.columnasModalOpen.set(false);
  }

  protected toggleColumna(col: keyof ColumnasVisibilidad): void {
    this.columnas.update((curr) => ({
      ...curr,
      [col]: !curr[col],
    }));
  }

  protected formatoMonto(n: number): string {
    return this.fmtPEN(n);
  }

  protected fmtPEN(n: number): string {
    return `S/ ${(n || 0).toLocaleString('es-PE', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`;
  }
}
