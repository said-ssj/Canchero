/** Marcador de sede compartido con el mapa de detalle. */
export function venueMapPin(L: any): any {
  return L.divIcon({
    className: 'canchero-map-marker',
    html: `
          <div style="position: relative; display: flex; flex-direction: column; align-items: center;">
            <div style="width: 36px; height: 36px; border-radius: 50%; background: #ef4444; color: white; display: flex; align-items: center; justify-content: center; box-shadow: 0 4px 14px rgba(239,68,68,0.6); border: 2.5px solid #ffffff;">
              <span class="material-symbols-outlined" style="font-size: 20px; line-height: 1;">sports_soccer</span>
            </div>
            <div style="width: 0; height: 0; border-left: 6px solid transparent; border-right: 6px solid transparent; border-top: 8px solid #ef4444; margin-top: -1px;"></div>
            <div style="width: 12px; height: 4px; border-radius: 50%; background: rgba(0,0,0,0.35); margin-top: 2px;"></div>
          </div>
        `,
    iconSize: [36, 48],
    iconAnchor: [18, 46],
  });
}
