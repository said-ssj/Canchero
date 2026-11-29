import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { firstValueFrom, timeout } from 'rxjs';
import { environment } from '@env/environment';

export interface GlobalDashboardData {
  desde: string;
  hasta: string;
  actualizadoEn: string;
  plataforma: {
    usuariosActivos: number;
    usuariosInactivos: number;
    duenosActivos: number;
    sedesActivas: number;
    sedesInactivas: number;
    canchasActivas: number;
    canchasInactivas: number;
  };
  periodo: {
    reservas: number;
    confirmadas: number;
    pendientes: number;
    canceladas: number;
    completadas: number;
    registrosPago: number;
    cobrosRegistrados: number;
  };
  atencion: {
    revisionesPendientes: number | null;
    pagosEnRevision: number | null;
    retencionesVencidas: number | null;
  };
  actividad: { fecha: string; reservas: number; cobros: number }[];
  sedes: { id: number; nombre: string; reservas: number; pendientes: number; cobros: number }[];
}

@Injectable({ providedIn: 'root' })
export class GlobalDashboardService {
  private readonly http = inject(HttpClient);
  load(desde: string, hasta: string) {
    return firstValueFrom(
      this.http
        .get<GlobalDashboardData>(`${environment.apiUrl}/admin/dashboard`, {
          params: { desde, hasta },
        })
        .pipe(timeout(30000)),
    );
  }
}
