import { normalizeText } from '@core/models/search.model';

export interface ResolvedSportSlug {
  readonly slug: string;
  readonly label: string;
  readonly formato?: string;
}

const SPORT_SLUG_MAP: Record<string, ResolvedSportSlug> = {
  'futbol-5': { slug: 'futbol-5', label: 'Fútbol 5', formato: 'f5' },
  f5: { slug: 'futbol-5', label: 'Fútbol 5', formato: 'f5' },
  futsal: { slug: 'futbol-5', label: 'Fútbol 5', formato: 'f5' },
  'futbol-6': { slug: 'futbol-6', label: 'Fútbol 6', formato: 'f6' },
  f6: { slug: 'futbol-6', label: 'Fútbol 6', formato: 'f6' },
  'futbol-7': { slug: 'futbol-7', label: 'Fútbol 7', formato: 'f7' },
  f7: { slug: 'futbol-7', label: 'Fútbol 7', formato: 'f7' },
  'futbol-8': { slug: 'futbol-8', label: 'Fútbol 8', formato: 'f8' },
  f8: { slug: 'futbol-8', label: 'Fútbol 8', formato: 'f8' },
  'futbol-9': { slug: 'futbol-9', label: 'Fútbol 9', formato: 'f9' },
  f9: { slug: 'futbol-9', label: 'Fútbol 9', formato: 'f9' },
  'futbol-11': { slug: 'futbol-11', label: 'Fútbol 11', formato: 'f11' },
  f11: { slug: 'futbol-11', label: 'Fútbol 11', formato: 'f11' },
  voley: { slug: 'voley', label: 'Vóley' },
  basquet: { slug: 'basquet', label: 'Básquet' },
  basket: { slug: 'basquet', label: 'Básquet' },
  padel: { slug: 'padel', label: 'Pádel' },
  tenis: { slug: 'tenis', label: 'Tenis' },
};

export function slugifySegment(value: string): string {
  return normalizeText(value)
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
}

export function resolveSportFromSlug(rawSlug: string | null | undefined): ResolvedSportSlug | null {
  const clean = slugifySegment(rawSlug || '');
  if (!clean) return null;
  if (SPORT_SLUG_MAP[clean]) return SPORT_SLUG_MAP[clean];
  return {
    slug: clean,
    label: capitalizeSlugWords(clean),
  };
}

export function resolveDistrictFromSlug(
  rawSlug: string | null | undefined,
  availableDistricts: readonly string[],
): string {
  const cleanSlug = slugifySegment(rawSlug || '');
  if (!cleanSlug) return '';

  const exact = availableDistricts.find((d) => slugifySegment(d) === cleanSlug);
  if (exact) return exact;

  const normalizedWords = cleanSlug.replace(/-/g, ' ');
  const partial = availableDistricts.find((d) => {
    const normD = normalizeText(d);
    return normD.endsWith(` ${normalizedWords}`) || normD.includes(normalizedWords);
  });
  if (partial) return partial;

  return capitalizeSlugWords(cleanSlug);
}

function capitalizeSlugWords(slug: string): string {
  return slug
    .split('-')
    .filter(Boolean)
    .map((part) => part.charAt(0).toUpperCase() + part.slice(1))
    .join(' ');
}
