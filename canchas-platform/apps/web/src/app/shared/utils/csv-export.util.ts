export type CsvDialect = 'comma' | 'semicolon';

export type CsvCell =
  | string
  | number
  | boolean
  | null
  | undefined
  | { kind: 'money'; value: number }
  | { kind: 'int'; value: number }
  | { kind: 'percent'; value: number }
  | { kind: 'text'; value: string };

export interface StructuredCsvTable {
  title?: string;
  headers: readonly string[];
  rows: readonly (readonly CsvCell[])[];
  footer?: readonly CsvCell[];
}

export interface StructuredCsvDocument {
  title: string;
  subtitle?: string;
  metadata: readonly [string, string][];
  sections: readonly StructuredCsvTable[];
}

export function csvMoney(value: number | null | undefined): CsvCell {
  const num = Number(value);
  return { kind: 'money', value: Number.isFinite(num) ? num : 0 };
}

export function csvInt(value: number | null | undefined): CsvCell {
  const num = Number(value);
  return { kind: 'int', value: Number.isFinite(num) ? Math.round(num) : 0 };
}

export function csvPercent(value: number | null | undefined): CsvCell {
  const num = Number(value);
  return { kind: 'percent', value: Number.isFinite(num) ? num : 0 };
}

export function csvText(value: string | null | undefined, emptyFallback = '—'): CsvCell {
  const clean =
    typeof value === 'string' ? value.trim() : value == null ? '' : String(value).trim();
  return { kind: 'text', value: clean || emptyFallback };
}

function formatNumberForDialect(value: number, decimals: number, dialect: CsvDialect): string {
  const safe = Number.isFinite(value) ? value : 0;
  const fixed = safe.toFixed(decimals);
  return dialect === 'semicolon' ? fixed.replace('.', ',') : fixed;
}

function formatTextCell(raw: string, delimiter: string): string {
  let text = raw.replace(/\r?\n/g, ' ').trim();
  const hasFormulaPrefix = /^\s*[=+\-@\t\r]/.test(text);
  if (hasFormulaPrefix) {
    text = `'${text}`;
  }
  const mustQuote =
    hasFormulaPrefix || text.includes(delimiter) || text.includes('"') || text.includes(',');
  if (!mustQuote) {
    return text;
  }
  return `"${text.replace(/"/g, '""')}"`;
}

function formatCsvCell(cell: CsvCell, dialect: CsvDialect): string {
  const delimiter = dialect === 'semicolon' ? ';' : ',';
  if (cell === null || cell === undefined) {
    return '—';
  }
  if (typeof cell === 'boolean') {
    return cell ? 'Sí' : 'No';
  }
  if (typeof cell === 'number') {
    if (!Number.isFinite(cell)) return '0';
    return Number.isInteger(cell) ? String(cell) : formatNumberForDialect(cell, 2, dialect);
  }
  if (typeof cell === 'string') {
    return formatTextCell(cell, delimiter);
  }
  switch (cell.kind) {
    case 'money':
      return formatNumberForDialect(cell.value, 2, dialect);
    case 'int':
      return String(Math.round(Number.isFinite(cell.value) ? cell.value : 0));
    case 'percent':
      return `${formatNumberForDialect(cell.value, 1, dialect)}%`;
    case 'text':
      return formatTextCell(cell.value, delimiter);
  }
}

export function buildStructuredCsv(
  doc: StructuredCsvDocument,
  dialect: CsvDialect = 'comma',
): string {
  const delimiter = dialect === 'semicolon' ? ';' : ',';
  const lines: string[] = [];
  const pushRow = (cells: readonly CsvCell[]) => {
    lines.push(cells.map((cell) => formatCsvCell(cell, dialect)).join(delimiter));
  };

  pushRow([doc.title]);
  if (doc.subtitle) {
    pushRow([doc.subtitle]);
  }
  lines.push('');

  for (const [label, value] of doc.metadata) {
    pushRow([label, csvText(value)]);
  }

  for (const section of doc.sections) {
    lines.push('');
    if (section.title) {
      pushRow([section.title]);
    }
    pushRow(section.headers);
    for (const row of section.rows) {
      pushRow(row);
    }
    if (section.footer) {
      pushRow(section.footer);
    }
  }

  return lines.join('\r\n');
}

export function downloadCsvFile(csvContent: string, filename: string): void {
  const blob = new Blob(['\uFEFF', csvContent], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

export function slugifyFilenamePart(value: string): string {
  const normalized = (value || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
  return normalized || 'reporte';
}

export function formatLimaDateTime(date = new Date()): string {
  const parts = new Intl.DateTimeFormat('en-CA', {
    timeZone: 'America/Lima',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(date);
  const get = (type: string) => parts.find((p) => p.type === type)?.value ?? '00';
  return `${get('day')}/${get('month')}/${get('year')} ${get('hour')}:${get('minute')} (Hora Perú)`;
}

export function formatIsoDatePE(iso?: string | null): string {
  const clean = typeof iso === 'string' ? iso.trim().slice(0, 10) : '';
  const match = clean.match(/^(\d{4})-(\d{2})-(\d{2})$/);
  if (!match) return clean || '—';
  return `${match[3]}/${match[2]}/${match[1]}`;
}
