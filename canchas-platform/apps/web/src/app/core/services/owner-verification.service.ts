import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { SecureFileService, SignedUrlResponse } from '@core/services/secure-file.service';
import { environment } from '@env/environment';
import { Observable } from 'rxjs';

export type VerificationStatus =
  'BORRADOR' | 'EN_REVISION' | 'VERIFICADA' | 'SUSPENDIDA' | 'RECHAZADA';

export interface OwnerVerificationApplication {
  id: string;
  userId: string;
  venueId: number | null;
  status: VerificationStatus;
  currentStep: number;
  tipoTitular: 'PERSONA_NATURAL' | 'EMPRESA';
  dni: string | null;
  nombresCompletos: string | null;
  ruc: string | null;
  razonSocial: string | null;
  rucEstadoSunat: string | null;
  rucCondicionSunat: string | null;
  rucActividadEconomica: string | null;
  reniecValidado: boolean;
  sunatValidado: boolean;
  telefonoContacto: string | null;
  telefonoVerificado: boolean;
  correoContacto: string | null;
  correoVerificado: boolean;
  archivoDniFrente: string | null;
  archivoDniReverso: string | null;
  archivoSelfieDni: string | null;
  tipoDocumentoLocal:
    'LICENCIA_MUNICIPAL' | 'TITULO_SUNARP' | 'CONTRATO_ALQUILER' | 'PODER_NOTARIAL' | null;
  archivoDocumentoLocal: string | null;
  nombreSede: string | null;
  direccionDeclarada: string | null;
  distritoDeclarado: string | null;
  latitudDeclarada: number | null;
  longitudDeclarada: number | null;
  googleMapsUrl: string | null;
  codigoFotoUnico: string;
  archivoFotoConCodigo: string | null;
  archivoFotoCanchaGps: string | null;
  gpsDistanciaMetros: number | null;
  gpsDentroTolerancia: boolean | null;
  videollamadaFecha: string | null;
  videollamadaEnlace: string | null;
  videollamadaEstado: 'PENDIENTE' | 'AGENDADA' | 'COMPLETADA' | 'NO_ASISTIO';
  visitaPresencialEstado: 'NO_PROGRAMADA' | 'PENDIENTE' | 'APROBADA' | 'OBSERVADA';
  visitaPresencialNotas: string | null;
  metodoCobro: 'CUENTA_BANCARIA' | 'YAPE' | null;
  bancoNombre: string | null;
  cuentaMasked: string | null;
  yapeTelefono: string | null;
  titularCobroNombre: string | null;
  titularCobroDocumento: string | null;
  titularCoincide: boolean;
  declaracionJuradaAceptada: boolean;
  declaracionJuradaVersion: string | null;
  declaracionJuradaAceptadaEn: string | null;
  enDisputaDireccion: boolean;
  checklistCapa1Identidad: boolean;
  checklistCapa2Local: boolean;
  checklistCapa3Cancha: boolean;
  checklistCapa4Cobro: boolean;
  checklistCapa5Jurada: boolean;
  motivoDecision: string | null;
  revisadoEn: string | null;
  proximaReverificacionEn: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface SaveDraftPayload {
  currentStep?: number;
  tipoTitular?: 'PERSONA_NATURAL' | 'EMPRESA';
  dni?: string | null;
  nombresCompletos?: string | null;
  ruc?: string | null;
  razonSocial?: string | null;
  rucActividadEconomica?: string | null;
  telefonoContacto?: string | null;
  correoContacto?: string | null;
  archivoDniFrente?: string | null;
  archivoDniReverso?: string | null;
  archivoSelfieDni?: string | null;
  tipoDocumentoLocal?: string | null;
  archivoDocumentoLocal?: string | null;
  nombreSede?: string | null;
  direccionDeclarada?: string | null;
  distritoDeclarado?: string | null;
  latitudDeclarada?: number | null;
  longitudDeclarada?: number | null;
  googleMapsUrl?: string | null;
  archivoFotoConCodigo?: string | null;
  archivoFotoCanchaGps?: string | null;
  videollamadaFecha?: string | null;
  metodoCobro?: 'CUENTA_BANCARIA' | 'YAPE' | null;
  bancoNombre?: string | null;
  cuentaOCciRaw?: string | null;
  yapeTelefono?: string | null;
  titularCobroNombre?: string | null;
  titularCobroDocumento?: string | null;
  declaracionJuradaAceptada?: boolean;
}

export interface SendOtpResponse {
  sent: boolean;
  channel: 'PHONE' | 'EMAIL';
  destinationMasked: string;
  expiresAt: string;
  devPreviewCode: string | null;
  notice: string;
}

export interface IdentityLookupResponse {
  configured: boolean;
  provider: string;
  status: string;
  dniFormatValid: boolean;
  rucFormatValid: boolean;
  reniecMatch: boolean | null;
  sunatActiveHabido: boolean | null;
  registeredNameOrBusiness: string | null;
  sunatEstado: string | null;
  sunatCondicion: string | null;
  sunatActividad: string | null;
  message: string;
}

export interface DecisionHistoryEntry {
  id: number;
  applicationId: string;
  actorId: string;
  actorRole: string;
  action: string;
  previousStatus: string | null;
  newStatus: string | null;
  reason: string | null;
  createdAt: string;
}

export interface AdminDetailResponse {
  application: OwnerVerificationApplication;
  history: DecisionHistoryEntry[];
}

export interface BookingProblemReport {
  id: string;
  bookingId: number;
  playerId: string;
  venueId: number;
  venueName: string;
  bookingDate: string;
  bookingSlot: string;
  paidAmount: number;
  reasonCode: 'CANCHA_NO_EXISTE' | 'NO_DEJARON_ENTRAR' | 'NO_COINCIDE_RESERVA' | 'OTRO';
  description: string;
  status: 'ABIERTO' | 'EN_REVISION' | 'REEMBOLSO_PENDIENTE' | 'REEMBOLSADO' | 'RECHAZADO';
  resolutionNotes: string | null;
  resolvedAt: string | null;
  createdAt: string;
}

export interface HeldPayoutItem {
  id: string;
  bookingId: number;
  venueId: number;
  venueName: string;
  ownerId: string;
  grossAmount: number;
  netOwnerAmount: number;
  matchEndAt: string;
  releasableFrom: string;
  newVenueRule: boolean;
  status: 'RETENIDO' | 'EN_DISPUTA' | 'DISPONIBLE' | 'LIBERADO' | 'REEMBOLSADO';
  releasedAt: string | null;
  blockReason: string | null;
}

@Injectable({ providedIn: 'root' })
export class OwnerVerificationService {
  private readonly http = inject(HttpClient);
  private readonly secureFiles = inject(SecureFileService);
  private readonly base = `${environment.apiUrl}/owner-verification`;
  private readonly protectionBase = `${environment.apiUrl}/booking-protection`;

  getOrCreateDraft(): Observable<OwnerVerificationApplication> {
    return this.http.get<OwnerVerificationApplication>(`${this.base}/me`);
  }

  saveDraft(id: string, payload: SaveDraftPayload): Observable<OwnerVerificationApplication> {
    return this.http.put<OwnerVerificationApplication>(`${this.base}/${id}/draft`, payload);
  }

  sendOtp(
    id: string,
    channel: 'PHONE' | 'EMAIL',
    destination: string,
  ): Observable<SendOtpResponse> {
    return this.http.post<SendOtpResponse>(`${this.base}/${id}/otp/send`, { channel, destination });
  }

  verifyOtp(
    id: string,
    channel: 'PHONE' | 'EMAIL',
    code: string,
  ): Observable<OwnerVerificationApplication> {
    return this.http.post<OwnerVerificationApplication>(`${this.base}/${id}/otp/verify`, {
      channel,
      code,
    });
  }

  lookupIdentity(id: string): Observable<IdentityLookupResponse> {
    return this.http.post<IdentityLookupResponse>(`${this.base}/${id}/lookup-identity`, {});
  }

  submitForReview(id: string): Observable<OwnerVerificationApplication> {
    return this.http.post<OwnerVerificationApplication>(`${this.base}/${id}/submit`, {});
  }

  // ==================== ADMIN ====================

  listAdminQueue(status = 'ALL'): Observable<OwnerVerificationApplication[]> {
    return this.http.get<OwnerVerificationApplication[]>(`${this.base}/admin/queue`, {
      params: { status },
    });
  }

  getAdminDetail(id: string): Observable<AdminDetailResponse> {
    return this.http.get<AdminDetailResponse>(`${this.base}/admin/${id}`);
  }

  updateAdminReview(
    id: string,
    payload: {
      checklistCapa1Identidad?: boolean;
      checklistCapa2Local?: boolean;
      checklistCapa3Cancha?: boolean;
      checklistCapa4Cobro?: boolean;
      checklistCapa5Jurada?: boolean;
      videollamadaFecha?: string | null;
      videollamadaEnlace?: string | null;
      videollamadaEstado?: string;
      visitaPresencialEstado?: string;
      visitaPresencialNotas?: string | null;
      rucEstadoActivoHabidoManual?: boolean;
    },
  ): Observable<OwnerVerificationApplication> {
    return this.http.put<OwnerVerificationApplication>(`${this.base}/admin/${id}/review`, payload);
  }

  approveApplication(
    id: string,
    reason: string,
    resolveDispute = false,
  ): Observable<OwnerVerificationApplication> {
    return this.http.post<OwnerVerificationApplication>(`${this.base}/admin/${id}/approve`, {
      reason,
      resolveDispute,
    });
  }

  rejectApplication(id: string, reason: string): Observable<OwnerVerificationApplication> {
    return this.http.post<OwnerVerificationApplication>(`${this.base}/admin/${id}/reject`, {
      reason,
    });
  }

  suspendApplication(id: string, reason: string): Observable<OwnerVerificationApplication> {
    return this.http.post<OwnerVerificationApplication>(`${this.base}/admin/${id}/suspend`, {
      reason,
    });
  }

  getAdminDocumentViewerUrl(appId: string, fileId: string): Observable<SignedUrlResponse> {
    return this.http.post<SignedUrlResponse>(
      `${this.base}/admin/${appId}/documents/${fileId}/viewer-url`,
      {},
    );
  }

  resolveViewerUrl(url: string): string {
    return this.secureFiles.resolveContentUrl(url);
  }

  // ==================== PROTECCIÓN DE RESERVAS ====================

  reportBookingProblem(
    bookingId: number,
    reasonCode: 'CANCHA_NO_EXISTE' | 'NO_DEJARON_ENTRAR' | 'NO_COINCIDE_RESERVA' | 'OTRO',
    description: string,
  ): Observable<BookingProblemReport> {
    return this.http.post<BookingProblemReport>(
      `${this.protectionBase}/${bookingId}/report-problem`,
      {
        reasonCode,
        description,
      },
    );
  }

  listAdminReports(): Observable<BookingProblemReport[]> {
    return this.http.get<BookingProblemReport[]>(`${this.protectionBase}/admin/reports`);
  }

  resolveAdminReport(
    reportId: string,
    approveRefund: boolean,
    notes: string,
  ): Observable<BookingProblemReport> {
    return this.http.post<BookingProblemReport>(
      `${this.protectionBase}/admin/reports/${reportId}/resolve`,
      { approveRefund, notes },
    );
  }

  listAdminPayouts(): Observable<HeldPayoutItem[]> {
    return this.http.get<HeldPayoutItem[]>(`${this.protectionBase}/admin/payouts`);
  }
}
