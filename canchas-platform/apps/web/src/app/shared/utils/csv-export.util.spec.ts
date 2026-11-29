import { describe, expect, it, vi } from 'vitest';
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
  type StructuredCsvDocument,
} from './csv-export.util';

describe('csv-export.util', () => {
  const sampleDoc: StructuredCsvDocument = {
    title: 'CANCHERO · REPORTE DE PRUEBA',
    subtitle: 'Sede Surco',
    metadata: [
      ['Sede', 'Complejo Surco'],
      ['Formula maliciosa', ' =SUM(A1:A2)'],
    ],
    sections: [
      {
        title: 'RESUMEN',
        headers: ['Concepto', 'Cantidad', 'Monto (S/)', 'Participación'],
        rows: [
          ['=HYPERLINK("http://evil","Click")', csvInt(3), csvMoney(125.5), csvPercent(50)],
          ['+1+1\nNueva linea', csvInt(2), csvMoney(125.5), csvPercent(50)],
          ['-cmd', csvInt(0), csvMoney(0), csvPercent(0)],
          ['@SUM(1,2)', csvInt(1), csvMoney(10), csvPercent(10)],
        ],
        footer: ['TOTAL', csvInt(6), csvMoney(261), csvPercent(100)],
      },
    ],
  };

  it('builds structured CSV with CRLF, unquoted numbers, and OWASP neutralization in comma dialect', () => {
    const csv = buildStructuredCsv(sampleDoc, 'comma');
    const lines = csv.split('\r\n');

    expect(lines[0]).toBe('CANCHERO · REPORTE DE PRUEBA');
    expect(lines[1]).toBe('Sede Surco');
    expect(lines[2]).toBe('');
    expect(lines).toContain('Formula maliciosa,"\'=SUM(A1:A2)"');
    expect(lines).toContain('"\'=HYPERLINK(""http://evil"",""Click"")",3,125.50,50.0%');
    expect(lines).toContain('"\'+1+1 Nueva linea",2,125.50,50.0%');
    expect(lines).toContain('"\'-cmd",0,0.00,0.0%');
    expect(lines).toContain('"\'@SUM(1,2)",1,10.00,10.0%');
    expect(lines[lines.length - 1]).toBe('TOTAL,6,261.00,100.0%');
  });

  it('supports semicolon regional dialect with comma decimals', () => {
    const csv = buildStructuredCsv(sampleDoc, 'semicolon');
    const lines = csv.split('\r\n');

    expect(lines).toContain('"\'=HYPERLINK(""http://evil"",""Click"")";3;125,50;50,0%');
    expect(lines[lines.length - 1]).toBe('TOTAL;6;261,00;100,0%');
  });

  it('downloads CSV with UTF-8 BOM and revokes URL synchronously', async () => {
    let capturedBlob: Blob | null = null;
    const createSpy = vi
      .spyOn(URL, 'createObjectURL')
      .mockImplementation((blob: Blob | MediaSource) => {
        capturedBlob = blob as Blob;
        return 'blob:csv-test';
      });
    const revokeSpy = vi.spyOn(URL, 'revokeObjectURL').mockImplementation(() => {});
    const clickSpy = vi.fn();
    const createElSpy = vi.spyOn(document, 'createElement').mockReturnValue({
      click: clickSpy,
      href: '',
      download: '',
    } as any);

    downloadCsvFile('A,B\r\n1,2', 'reporte.csv');

    expect(createSpy).toHaveBeenCalledOnce();
    expect(clickSpy).toHaveBeenCalledOnce();
    expect(revokeSpy).toHaveBeenCalledWith('blob:csv-test');
    expect(capturedBlob).not.toBeNull();
    const bytes = new Uint8Array(await capturedBlob!.arrayBuffer());
    expect(bytes[0]).toBe(0xef);
    expect(bytes[1]).toBe(0xbb);
    expect(bytes[2]).toBe(0xbf);

    createSpy.mockRestore();
    revokeSpy.mockRestore();
    createElSpy.mockRestore();
  });

  it('formats Peruvian dates, Lima datetimes, empty fallbacks, and filename slugs', () => {
    expect(formatIsoDatePE('2026-11-25')).toBe('25/11/2026');
    expect(formatIsoDatePE('')).toBe('—');
    expect(formatLimaDateTime(new Date('2026-11-25T19:30:00Z'))).toBe(
      '25/11/2026 14:30 (Hora Perú)',
    );
    expect(slugifyFilenamePart('Complejo Atlético San Borja')).toBe('complejo-atletico-san-borja');
    expect(csvText('   ')).toEqual({ kind: 'text', value: '—' });
  });
});
