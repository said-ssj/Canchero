import { existsSync, readFileSync, unlinkSync, writeFileSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const webRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const monorepoRoot = resolve(webRoot, '../..');
const candidateEnvPaths = [
  resolve(monorepoRoot, '.env.local'),
  resolve(webRoot, '../../.env.local'),
  resolve(webRoot, '.env.local'),
];
const envPath = candidateEnvPaths.find((p) => existsSync(p)) || candidateEnvPaths[0];
const outputPath = resolve(webRoot, 'src/environments/environment.local.ts');

function parseEnv(contents) {
  const values = {};

  for (const line of contents.replace(/^\uFEFF/, '').split(/\r?\n/)) {
    const match = line.match(/^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$/);
    if (!match) continue;

    let value = match[2];
    if (
      value.length >= 2 &&
      ((value.startsWith('"') && value.endsWith('"')) ||
        (value.startsWith("'") && value.endsWith("'")))
    ) {
      value = value.slice(1, -1);
    }
    values[match[1]] = value;
  }

  return values;
}

const fileValues = existsSync(envPath)
  ? parseEnv(readFileSync(envPath, 'utf8'))
  : {};
const value = (...candidates) => candidates.find((candidate) => candidate?.trim());
const supabaseUrl = value(
  process.env.SUPABASE_URL,
  process.env.VITE_SUPABASE_URL,
  fileValues.SUPABASE_URL,
  fileValues.VITE_SUPABASE_URL,
);
const anonKey = value(
  process.env.SUPABASE_ANON_KEY,
  process.env.VITE_SUPABASE_ANON_KEY,
  fileValues.SUPABASE_ANON_KEY,
  fileValues.VITE_SUPABASE_ANON_KEY,
);
const googleMapsApiKey = value(
  process.env.GOOGLE_MAPS_API_KEY,
  process.env.VITE_GOOGLE_MAPS_API_KEY,
  fileValues.GOOGLE_MAPS_API_KEY,
  fileValues.VITE_GOOGLE_MAPS_API_KEY,
);
const apiUrl = value(
  process.env.API_URL,
  process.env.VITE_API_URL,
  fileValues.API_URL,
  fileValues.VITE_API_URL,
);
const business = {
  name: value(process.env.BUSINESS_LEGAL_NAME, fileValues.BUSINESS_LEGAL_NAME) || '',
  taxId: value(process.env.BUSINESS_TAX_ID, fileValues.BUSINESS_TAX_ID) || '',
  email: value(process.env.BUSINESS_EMAIL, fileValues.BUSINESS_EMAIL) || '',
  phone: value(process.env.BUSINESS_PHONE, fileValues.BUSINESS_PHONE) || '',
  address: value(process.env.BUSINESS_ADDRESS, fileValues.BUSINESS_ADDRESS) || '',
  privacyEmail: value(process.env.PRIVACY_CONTACT_EMAIL, fileValues.PRIVACY_CONTACT_EMAIL) || '',
  complaintsBookUrl: value(process.env.COMPLAINTS_BOOK_URL, fileValues.COMPLAINTS_BOOK_URL) || '',
};
const cloudBuild = process.env.VERCEL === '1' || process.env.RENDER === 'true';

if (!supabaseUrl || !anonKey) {
  if (existsSync(outputPath)) unlinkSync(outputPath);
  console.error(
    `Faltan SUPABASE_URL y/o SUPABASE_ANON_KEY. Configúralas en ${envPath} ` +
      'o como variables de entorno antes de iniciar o compilar la app.',
  );
  process.exit(1);
}

if (/YOUR_PROJECT_REF|TU_PROJECT_REF|your-supabase-publishable-key|TU_CLAVE_PUBLISHABLE_O_ANON/i.test(`${supabaseUrl} ${anonKey}`)) {
  if (existsSync(outputPath)) unlinkSync(outputPath);
  console.error(`Reemplaza los valores de ejemplo de Supabase en ${envPath} antes de iniciar o compilar la app.`);
  process.exit(1);
}

if (anonKey.startsWith('sb_secret_')) {
  if (existsSync(outputPath)) unlinkSync(outputPath);
  console.error('No uses una clave secreta de Supabase en el frontend. Usa la clave publishable/anon.');
  process.exit(1);
}

try {
  const parsedUrl = new URL(supabaseUrl);
  const localHosts = new Set(['localhost', '127.0.0.1', '[::1]']);
  const isLocalHttp = parsedUrl.protocol === 'http:' && localHosts.has(parsedUrl.hostname);
  if (parsedUrl.protocol !== 'https:' && !isLocalHttp) {
    throw new Error('La URL debe usar HTTPS, excepto en localhost.');
  }
} catch (error) {
  console.error(`SUPABASE_URL no es válida: ${error.message}`);
  process.exit(1);
}

if (cloudBuild && !apiUrl) {
  if (existsSync(outputPath)) unlinkSync(outputPath);
  console.error('API_URL es obligatoria en Vercel/Render y debe terminar en /api.');
  process.exit(1);
}

if (apiUrl) {
  try {
    const parsedApiUrl = new URL(apiUrl);
    const localHosts = new Set(['localhost', '127.0.0.1', '[::1]']);
    const isLocalHttp = parsedApiUrl.protocol === 'http:' && localHosts.has(parsedApiUrl.hostname);
    if (parsedApiUrl.protocol !== 'https:' && !isLocalHttp) {
      throw new Error('La API_URL debe usar HTTPS en producción, o HTTP en localhost.');
    }
    if (parsedApiUrl.username || parsedApiUrl.password || parsedApiUrl.search || parsedApiUrl.hash
        || !parsedApiUrl.pathname.replace(/\/+$/, '').endsWith('/api')) {
      throw new Error('API_URL debe terminar en /api, sin credenciales, consulta ni fragmento.');
    }
    if (cloudBuild && (parsedApiUrl.protocol !== 'https:' || localHosts.has(parsedApiUrl.hostname)
        || parsedApiUrl.hostname.endsWith('.localhost'))) {
      throw new Error('API_URL en la nube debe ser publica y HTTPS, no localhost.');
    }
  } catch (error) {
    if (existsSync(outputPath)) unlinkSync(outputPath);
    console.error(`API_URL no es válida: ${error.message}`);
    process.exit(1);
  }
}

function sanitizePublicEmail(raw) {
  const clean = String(raw || '').trim();
  return /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(clean) ? clean : '';
}

function sanitizeWhatsappDigits(raw) {
  const digits = String(raw || '').replace(/\D/g, '');
  if (/^9\d{8}$/.test(digits)) return `51${digits}`;
  return /^\d{9,15}$/.test(digits) ? digits : '';
}

function sanitizeHttpsUrl(raw) {
  const clean = String(raw || '').trim();
  if (!clean) return '';
  try {
    const parsed = new URL(clean);
    return parsed.protocol === 'https:' ? parsed.toString() : '';
  } catch {
    return '';
  }
}

const contactEmail = sanitizePublicEmail(
  value(process.env.PUBLIC_CONTACT_EMAIL, process.env.VITE_PUBLIC_CONTACT_EMAIL, fileValues.PUBLIC_CONTACT_EMAIL, fileValues.VITE_PUBLIC_CONTACT_EMAIL),
);
const contactWhatsapp = sanitizeWhatsappDigits(
  value(process.env.PUBLIC_CONTACT_WHATSAPP, process.env.VITE_PUBLIC_CONTACT_WHATSAPP, fileValues.PUBLIC_CONTACT_WHATSAPP, fileValues.VITE_PUBLIC_CONTACT_WHATSAPP),
);
const contactAddress =
  value(process.env.PUBLIC_CONTACT_ADDRESS, process.env.VITE_PUBLIC_CONTACT_ADDRESS, fileValues.PUBLIC_CONTACT_ADDRESS, fileValues.VITE_PUBLIC_CONTACT_ADDRESS) ||
  'Lima, Perú';
const socialInstagram = sanitizeHttpsUrl(
  value(process.env.PUBLIC_SOCIAL_INSTAGRAM, process.env.VITE_PUBLIC_SOCIAL_INSTAGRAM, fileValues.PUBLIC_SOCIAL_INSTAGRAM, fileValues.VITE_PUBLIC_SOCIAL_INSTAGRAM),
);
const socialFacebook = sanitizeHttpsUrl(
  value(process.env.PUBLIC_SOCIAL_FACEBOOK, process.env.VITE_PUBLIC_SOCIAL_FACEBOOK, fileValues.PUBLIC_SOCIAL_FACEBOOK, fileValues.VITE_PUBLIC_SOCIAL_FACEBOOK),
);
const socialTiktok = sanitizeHttpsUrl(
  value(process.env.PUBLIC_SOCIAL_TIKTOK, process.env.VITE_PUBLIC_SOCIAL_TIKTOK, fileValues.PUBLIC_SOCIAL_TIKTOK, fileValues.VITE_PUBLIC_SOCIAL_TIKTOK),
);

const generated = {
  localCatalogPreview: !cloudBuild
    && value(process.env.CANCHERO_LOCAL_CATALOG_PREVIEW, fileValues.CANCHERO_LOCAL_CATALOG_PREVIEW) === 'true'
    && ['development', 'test'].includes(value(process.env.APP_ENVIRONMENT, fileValues.APP_ENVIRONMENT) || 'development')
    && ['localhost', '127.0.0.1', '[::1]'].includes(new URL(apiUrl || 'http://localhost:8090/api').hostname),
  sentryEnabled: value(process.env.SENTRY_ENABLED, fileValues.SENTRY_ENABLED) === 'true',
  sentryFrontendDsn: value(process.env.SENTRY_FRONTEND_DSN, fileValues.SENTRY_FRONTEND_DSN) || '',
  appEnvironment: value(process.env.APP_ENVIRONMENT, fileValues.APP_ENVIRONMENT) || (cloudBuild ? 'production' : 'development'),
  appRelease: value(process.env.APP_RELEASE, process.env.VERCEL_GIT_COMMIT_SHA, fileValues.APP_RELEASE) || '',
  googleAuthEnabled: value(process.env.GOOGLE_AUTH_ENABLED, fileValues.GOOGLE_AUTH_ENABLED) === 'true',
  // ID de cliente OAuth web (público): activa el botón de Google Identity Services.
  googleClientId: value(process.env.GOOGLE_CLIENT_ID, fileValues.GOOGLE_CLIENT_ID) || '',
  url: supabaseUrl.replace(/\/+$/, ''),
  anonKey,
  googleMapsApiKey: googleMapsApiKey || undefined,
  apiUrl: apiUrl ? apiUrl.replace(/\/+$/, '') : undefined,
  contact: {
    email: contactEmail,
    whatsapp: contactWhatsapp,
    address: contactAddress,
    instagram: socialInstagram,
    facebook: socialFacebook,
    tiktok: socialTiktok,
  },
  business,
};

writeFileSync(
  outputPath,
  `export const supabaseConfiguration = Object.freeze(${JSON.stringify(generated, null, 2)});\n`,
  'utf8',
);
console.log('Configuración de Supabase cargada para el frontend.');
