import { normalizeText } from '@core/models/search.model';
import type { Venue } from '@shared/models/venue.model';

export type PeruZoneId =
  'lima-centro' | 'lima-norte' | 'lima-sur' | 'lima-este' | 'callao' | 'otras-ciudades';

export interface PeruZoneOption {
  readonly id: PeruZoneId;
  readonly label: string;
}

export const PERU_ZONES: readonly PeruZoneOption[] = [
  { id: 'lima-centro', label: 'Lima Centro' },
  { id: 'lima-norte', label: 'Lima Norte' },
  { id: 'lima-sur', label: 'Lima Sur' },
  { id: 'lima-este', label: 'Lima Este' },
  { id: 'callao', label: 'Callao' },
  { id: 'otras-ciudades', label: 'Otras ciudades' },
];

const CALLAO_DISTRICTS = new Set([
  'callao',
  'bellavista',
  'carmen de la legua',
  'carmen de la legua reynoso',
  'la perla',
  'la punta',
  'ventanilla',
  'mi peru',
]);

const LIMA_NORTE_DISTRICTS = new Set([
  'los olivos',
  'san martin de porres',
  'independencia',
  'comas',
  'puente piedra',
  'carabayllo',
  'ancon',
  'santa rosa',
]);

const LIMA_SUR_DISTRICTS = new Set([
  'chorrillos',
  'san juan de miraflores',
  'villa maria del triunfo',
  'villa el salvador',
  'lurin',
  'pachacamac',
  'punta hermosa',
  'punta negra',
  'san bartolo',
  'santa maria del mar',
  'pucusana',
]);

const LIMA_ESTE_DISTRICTS = new Set([
  'la molina',
  'ate',
  'ate vitarte',
  'santa anita',
  'san juan de lurigancho',
  'el agustino',
  'lurigancho',
  'chosica',
  'chaclacayo',
  'cieneguilla',
]);

export function classifyVenueZone(venue: Pick<Venue, 'distrito' | 'ciudad'>): PeruZoneId {
  const district = normalizeText(venue.distrito).replace(/\s+/g, ' ');
  const city = normalizeText(venue.ciudad).replace(/\s+/g, ' ');

  if (CALLAO_DISTRICTS.has(district) || city.includes('callao')) {
    return 'callao';
  }
  if (LIMA_NORTE_DISTRICTS.has(district)) {
    return 'lima-norte';
  }
  if (LIMA_SUR_DISTRICTS.has(district)) {
    return 'lima-sur';
  }
  if (LIMA_ESTE_DISTRICTS.has(district)) {
    return 'lima-este';
  }
  if (!city || city.includes('lima')) {
    return 'lima-centro';
  }
  return 'otras-ciudades';
}

export function isVenueInLimaMetro(venue: Pick<Venue, 'ciudad' | 'distrito'>): boolean {
  const city = normalizeText(venue.ciudad);
  if (city.includes('lima') || city.includes('callao')) return true;
  const zone = classifyVenueZone(venue);
  return city === '' && zone !== 'otras-ciudades';
}

export function hasValidCoordinates(venue: Pick<Venue, 'latitud' | 'longitud'>): boolean {
  const lat = Number(venue.latitud);
  const lng = Number(venue.longitud);
  return (
    venue.latitud !== undefined &&
    venue.latitud !== null &&
    venue.longitud !== undefined &&
    venue.longitud !== null &&
    Number.isFinite(lat) &&
    Number.isFinite(lng) &&
    !(lat === 0 && lng === 0) &&
    lat >= -90 &&
    lat <= 90 &&
    lng >= -180 &&
    lng <= 180
  );
}

export interface SportSummaryItem {
  readonly key: string;
  readonly label: string;
  readonly icon: string;
  readonly venueCount: number;
  readonly courtCount: number;
  readonly queryParams: Record<string, string>;
}

interface CanonicalSportMeta {
  readonly key: string;
  readonly label: string;
  readonly icon: string;
  readonly order: number;
  readonly formato?: string;
}

const CANONICAL_SPORTS: readonly CanonicalSportMeta[] = [
  { key: 'futbol-5', label: 'Fútbol 5', icon: 'sports_soccer', order: 1, formato: 'f5' },
  { key: 'futbol-7', label: 'Fútbol 7', icon: 'sports_soccer', order: 2, formato: 'f7' },
  { key: 'futbol-6', label: 'Fútbol 6', icon: 'sports_soccer', order: 3, formato: 'f6' },
  { key: 'futbol-8', label: 'Fútbol 8', icon: 'sports_soccer', order: 4, formato: 'f8' },
  { key: 'futbol-9', label: 'Fútbol 9', icon: 'sports_soccer', order: 5, formato: 'f9' },
  { key: 'futbol-11', label: 'Fútbol 11', icon: 'sports_soccer', order: 6, formato: 'f11' },
  { key: 'voley', label: 'Vóley', icon: 'sports_volleyball', order: 7 },
  { key: 'basquet', label: 'Básquet', icon: 'sports_basketball', order: 8 },
  { key: 'padel', label: 'Pádel', icon: 'sports_tennis', order: 9 },
  { key: 'tenis', label: 'Tenis', icon: 'sports_tennis', order: 10 },
];

function resolveSportMeta(rawLabel: string): CanonicalSportMeta {
  const clean = normalizeText(rawLabel).replaceAll('-', ' ').replace(/\s+/g, ' ');
  if (clean === 'f5' || clean.includes('futbol 5') || clean.includes('futsal')) {
    return CANONICAL_SPORTS[0];
  }
  if (clean === 'f7' || clean.includes('futbol 7')) {
    return CANONICAL_SPORTS[1];
  }
  if (clean === 'f6' || clean.includes('futbol 6')) {
    return CANONICAL_SPORTS[2];
  }
  if (clean === 'f8' || clean.includes('futbol 8')) {
    return CANONICAL_SPORTS[3];
  }
  if (clean === 'f9' || clean.includes('futbol 9')) {
    return CANONICAL_SPORTS[4];
  }
  if (clean === 'f11' || clean.includes('futbol 11')) {
    return CANONICAL_SPORTS[5];
  }
  if (clean.includes('voley')) {
    return CANONICAL_SPORTS[6];
  }
  if (clean.includes('basquet') || clean.includes('basket')) {
    return CANONICAL_SPORTS[7];
  }
  if (clean.includes('padel')) {
    return CANONICAL_SPORTS[8];
  }
  if (clean.includes('tenis')) {
    return CANONICAL_SPORTS[9];
  }
  return {
    key: clean || 'deporte',
    label: rawLabel.trim(),
    icon: clean.includes('futbol') ? 'sports_soccer' : 'sports',
    order: 100,
  };
}

export function buildAvailableSportsSummary(venues: readonly Venue[]): SportSummaryItem[] {
  const map = new Map<
    string,
    {
      meta: CanonicalSportMeta;
      venueIds: Set<string>;
      courtCount: number;
    }
  >();

  for (const venue of venues) {
    for (const court of venue.canchas ?? []) {
      if (!court.disponible) continue;
      const raw = (court.formato || court.tipo || '').trim();
      if (!raw) continue;
      const meta = resolveSportMeta(raw);
      let entry = map.get(meta.key);
      if (!entry) {
        entry = { meta, venueIds: new Set<string>(), courtCount: 0 };
        map.set(meta.key, entry);
      }
      entry.venueIds.add(venue.id);
      entry.courtCount += 1;
    }
  }

  return [...map.values()]
    .filter((entry) => entry.venueIds.size > 0)
    .sort((a, b) => {
      if (a.meta.order !== b.meta.order) return a.meta.order - b.meta.order;
      return a.meta.label.localeCompare(b.meta.label, 'es');
    })
    .map((entry) => {
      const queryParams: Record<string, string> = { deporte: entry.meta.label };
      if (entry.meta.formato) {
        queryParams['formato'] = entry.meta.formato;
      }
      return {
        key: entry.meta.key,
        label: entry.meta.label,
        icon: entry.meta.icon,
        venueCount: entry.venueIds.size,
        courtCount: entry.courtCount,
        queryParams,
      };
    });
}
