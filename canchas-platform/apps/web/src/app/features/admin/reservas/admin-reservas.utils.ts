import type {
  AdminReservationRow,
  CourtOption,
  TimeTrancheBreakdown,
} from './admin-reservas.models';
import {
  buildStructuredCsv,
  csvInt,
  csvMoney,
  csvText,
  formatIsoDatePE,
  formatLimaDateTime,
  type CsvDialect,
} from '@shared/utils/csv-export.util';

export interface ReservationCsvOptions {
  venueName?: string;
  filterLabel?: string;
  courtLabel?: string;
  searchQuery?: string;
  dialect?: CsvDialect;
  generatedAt?: Date;
}

export function limaDate(date = new Date()): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'America/Lima',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(date);
  const part = (type: string) => parts.find((p) => p.type === type)!.value;
  return `${part('year')}-${part('month')}-${part('day')}`;
}

export function addCalendarDays(date: string, days: number): string {
  const value = new Date(`${date}T12:00:00Z`);
  value.setUTCDate(value.getUTCDate() + days);
  return value.toISOString().slice(0, 10);
}

export function timeStringToMinutes(time: string): number {
  const [hours = 0, minutes = 0] = time.split(':').map((t) => parseInt(t, 10) || 0);
  return hours * 60 + minutes;
}

export function minutesToTimeString(totalMinutes: number): string {
  const normalized = Math.max(0, totalMinutes % (24 * 60));
  const hours = Math.floor(normalized / 60);
  const minutes = normalized % 60;
  return `${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}`;
}

export function addHoursToTime(time: string, hours: number): string {
  const minutes = timeStringToMinutes(time) + hours * 60;
  return minutesToTimeString(minutes);
}

export function isTimeOverlap(start1: string, end1: string, start2: string, end2: string): boolean {
  return start1 < end2 && end1 > start2;
}

export function calculateBookingPrice(
  court: CourtOption | null | undefined,
  startHour: string,
  durationHours: number,
): { total: number; breakdown: TimeTrancheBreakdown[] } {
  if (!court || durationHours <= 0) {
    return { total: 0, breakdown: [] };
  }

  const startMinutes = timeStringToMinutes(startHour);
  const nightStartMinutes = timeStringToMinutes(court.hora_inicio_noche || '18:00');
  const dayPrice = court.precio_hora ?? 80;
  const nightPrice = court.precio_hora_noche ?? court.precio_hora ?? 100;

  const breakdown: TimeTrancheBreakdown[] = [];
  let total = 0;

  for (let i = 0; i < durationHours; i++) {
    const slotStartMin = startMinutes + i * 60;
    const slotEndMin = slotStartMin + 60;
    const slotStartStr = minutesToTimeString(slotStartMin);
    const slotEndStr = minutesToTimeString(slotEndMin);
    const isNight = slotStartMin >= nightStartMinutes;
    const price = isNight ? nightPrice : dayPrice;

    breakdown.push({
      tranche: `${slotStartStr} - ${slotEndStr}`,
      price,
      isNight,
    });
    total += price;
  }

  return { total, breakdown };
}

function formatReservationStatus(estado: string): string {
  switch (String(estado || '').toLowerCase()) {
    case 'confirmada':
      return 'Confirmada';
    case 'pendiente':
      return 'Pendiente';
    case 'completada':
      return 'Completada';
    case 'cancelada':
      return 'Cancelada';
    default:
      return estado || 'Sin estado';
  }
}

export function reservationCsv(
  rows: readonly AdminReservationRow[],
  options: ReservationCsvOptions = {},
): string {
  const dialect = options.dialect ?? 'comma';
  const round2 = (n: number) => Math.round(n * 100) / 100;
  const sorted = [...rows].sort((a, b) => {
    const ka = `${a.reserva.fecha}_${a.reserva.hora_inicio}_${a.codigoPase}`;
    const kb = `${b.reserva.fecha}_${b.reserva.hora_inicio}_${b.codigoPase}`;
    return ka.localeCompare(kb);
  });

  const statusCounts = {
    confirmada: 0,
    pendiente: 0,
    completada: 0,
    cancelada: 0,
  };
  let checkIns = 0;
  let totalReservado = 0;
  let totalCobrado = 0;
  let totalSaldo = 0;

  const courtBreakdown = new Map<
    string,
    { count: number; total: number; cobrado: number; saldo: number }
  >();

  for (const row of sorted) {
    const estado = String(row.estado || '').toLowerCase();
    if (estado in statusCounts) {
      statusCounts[estado as keyof typeof statusCounts] += 1;
    }
    if (row.checkInRealizado) {
      checkIns += 1;
    }
    const total = Number(row.montoTotal ?? row.monto ?? 0);
    const cobrado = Number(row.adelanto ?? row.monto ?? 0);
    const saldo = Number(row.saldo ?? 0);
    totalReservado = round2(totalReservado + total);
    totalCobrado = round2(totalCobrado + cobrado);
    totalSaldo = round2(totalSaldo + saldo);

    const courtName = row.canchaNombre || 'Sin cancha';
    const current = courtBreakdown.get(courtName) ?? { count: 0, total: 0, cobrado: 0, saldo: 0 };
    courtBreakdown.set(courtName, {
      count: current.count + 1,
      total: round2(current.total + total),
      cobrado: round2(current.cobrado + cobrado),
      saldo: round2(current.saldo + saldo),
    });
  }

  const estadoDetalle = [
    `${statusCounts.confirmada} confirmadas`,
    `${statusCounts.pendiente} pendientes`,
    `${statusCounts.completada} completadas`,
    `${statusCounts.cancelada} canceladas`,
  ].join(' · ');

  const filterDesc = [
    `Vista: ${options.filterLabel || 'Todas'}`,
    `Cancha: ${options.courtLabel || 'Todas las canchas'}`,
    options.searchQuery?.trim() ? `Búsqueda: "${options.searchQuery.trim()}"` : '',
  ]
    .filter(Boolean)
    .join(' · ');

  return buildStructuredCsv(
    {
      title: 'CANCHERO · REPORTE DE RESERVAS Y OPERACIONES',
      metadata: [
        ['Sede', options.venueName || 'Sede seleccionada'],
        ['Filtros aplicados', filterDesc],
        ['Moneda', 'Soles peruanos (PEN - S/)'],
        ['Generado el', formatLimaDateTime(options.generatedAt)],
        ['Total de reservas exportadas', String(sorted.length)],
      ],
      sections: [
        {
          title: 'RESUMEN DE RESERVAS EXPORTADAS',
          headers: ['Indicador', 'Cantidad / Monto', 'Detalle'],
          rows: [
            ['Total de reservas', csvInt(sorted.length), estadoDetalle],
            ['Check-ins realizados', csvInt(checkIns), `De ${sorted.length} reservas exportadas`],
            ['Importe total reservado (S/)', csvMoney(totalReservado), 'Suma del filtro actual'],
            ['Total cobrado / adelantos (S/)', csvMoney(totalCobrado), 'Pagos registrados'],
            ['Saldo pendiente por cobrar (S/)', csvMoney(totalSaldo), 'Por regularizar en sede'],
          ],
        },
        {
          title: 'RESUMEN POR CANCHA',
          headers: ['Cancha', 'Reservas', 'Total (S/)', 'Cobrado (S/)', 'Saldo pendiente (S/)'],
          rows: [...courtBreakdown.entries()]
            .sort((a, b) => b[1].total - a[1].total || a[0].localeCompare(b[0]))
            .map(([court, stats]) => [
              csvText(court),
              csvInt(stats.count),
              csvMoney(stats.total),
              csvMoney(stats.cobrado),
              csvMoney(stats.saldo),
            ]),
          footer: [
            'TOTAL',
            csvInt(sorted.length),
            csvMoney(totalReservado),
            csvMoney(totalCobrado),
            csvMoney(totalSaldo),
          ],
        },
        {
          title: 'DETALLE DE RESERVAS',
          headers: [
            'N°',
            'Código de pase',
            'Fecha',
            'Horario',
            'Cancha',
            'Titular',
            'Tipo de cliente',
            'Teléfono',
            'Estado',
            'Check-in',
            'Total (S/)',
            'Pagado / Adelanto (S/)',
            'Saldo pendiente (S/)',
            'Método de pago',
            'N° de operación',
          ],
          rows: sorted.map((row, index) => [
            csvInt(index + 1),
            csvText(row.codigoPase),
            formatIsoDatePE(row.reserva.fecha),
            csvText(row.horario),
            csvText(row.canchaNombre),
            csvText(row.jugadorNombre),
            row.esClienteSinCuenta ? 'Presencial (Sin cuenta)' : 'Cliente Registrado',
            csvText(row.telefono),
            formatReservationStatus(row.estado),
            row.checkInRealizado ? 'Realizado' : 'Pendiente',
            csvMoney(row.montoTotal ?? row.monto),
            csvMoney(row.adelanto ?? row.monto),
            csvMoney(row.saldo ?? 0),
            csvText(row.metodo),
            csvText(row.operacion),
          ]),
          footer: [
            '',
            'TOTALES',
            '',
            '',
            '',
            '',
            '',
            '',
            '',
            csvInt(checkIns),
            csvMoney(totalReservado),
            csvMoney(totalCobrado),
            csvMoney(totalSaldo),
            '',
            '',
          ],
        },
      ],
    },
    dialect,
  );
}
