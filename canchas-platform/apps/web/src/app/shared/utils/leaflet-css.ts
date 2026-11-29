let leafletCssPromise: Promise<void> | null = null;

/**
 * Carga diferida de leaflet.css al inicializar por primera vez un mapa en el cliente.
 */
export function ensureLeafletStyles(): Promise<void> {
  if (typeof document === 'undefined') {
    return Promise.resolve();
  }
  if (typeof navigator !== 'undefined' && /jsdom/i.test(navigator.userAgent)) {
    return Promise.resolve();
  }
  const existing = document.getElementById('canchero-leaflet-css');
  if (existing) {
    return leafletCssPromise ?? Promise.resolve();
  }
  leafletCssPromise = new Promise<void>((resolve) => {
    const link = document.createElement('link');
    link.id = 'canchero-leaflet-css';
    link.rel = 'stylesheet';
    link.href = '/styles/leaflet.css';
    link.onload = () => resolve();
    link.onerror = () => resolve();
    setTimeout(resolve, 2500);
    document.head.appendChild(link);
  });
  return leafletCssPromise;
}
