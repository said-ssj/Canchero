import { inject, Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { environment } from '@env/environment';
import { Observable } from 'rxjs';

export interface TermsData {
  tipo?: string;
  version: string;
  contenido: string;
  actualizadoEn: string;
  actualizadoPor: string;
}

export interface UpdateTermsPayload {
  version: string;
  contenido: string;
}

@Injectable({ providedIn: 'root' })
export class TermsAdminService {
  private readonly http = inject(HttpClient);
  private readonly url = `${environment.apiUrl}/terms`;

  getTerms(): Observable<TermsData> {
    return this.http.get<TermsData>(this.url);
  }

  updateTerms(payload: UpdateTermsPayload): Observable<TermsData> {
    return this.http.put<TermsData>(this.url, payload);
  }

  getDocument(tipo: 'terminos' | 'privacidad'): Observable<TermsData> {
    return this.http.get<TermsData>(`${this.url}/document/${tipo}`);
  }

  updateDocument(
    tipo: 'terminos' | 'privacidad',
    payload: UpdateTermsPayload,
  ): Observable<TermsData> {
    return this.http.put<TermsData>(`${this.url}/document/${tipo}`, payload);
  }
}
