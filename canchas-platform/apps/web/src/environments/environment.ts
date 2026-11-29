import { supabaseConfiguration } from './environment.local';

const publicContact = ((supabaseConfiguration as any).contact || {}) as Record<
  string,
  string | undefined
>;

export const environment = {
  localCatalogPreview: (supabaseConfiguration as any).localCatalogPreview === true,
  sentryEnabled: (supabaseConfiguration as any).sentryEnabled === true,
  sentryDsn: (supabaseConfiguration as any).sentryFrontendDsn || '',
  appEnvironment: (supabaseConfiguration as any).appEnvironment || 'development',
  appRelease: (supabaseConfiguration as any).appRelease || '',
  production: false,
  supabaseUrl: supabaseConfiguration.url,
  supabaseAnonKey: supabaseConfiguration.anonKey,
  googleAuthEnabled: supabaseConfiguration.googleAuthEnabled,
  googleClientId: ((supabaseConfiguration as any).googleClientId as string) || '',
  googleMapsApiKey: (supabaseConfiguration as any).googleMapsApiKey || '',
  apiUrl: (supabaseConfiguration as any).apiUrl || 'http://localhost:8080/api',
  contact: {
    email: (publicContact['email'] || '').trim(),
    whatsapp: (publicContact['whatsapp'] || '').trim(),
    address: (publicContact['address'] || 'Lima, Perú').trim(),
    instagram: (publicContact['instagram'] || '').trim(),
    facebook: (publicContact['facebook'] || '').trim(),
    tiktok: (publicContact['tiktok'] || '').trim(),
  },
  business: supabaseConfiguration.business,
  isDemoMode: false,
};
