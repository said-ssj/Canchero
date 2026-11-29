package pe.canchero.backend.service.verification;

import java.text.Normalizer;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Modelos de dominio, DTOs y utilidades deterministas de verificación anti-fraude (Fase 3).
 */
public final class VerificationModels {

    private static final int[] RUC_WEIGHTS = {5, 4, 3, 2, 7, 6, 5, 4, 3, 2};
    private static final Set<String> VALID_RUC_PREFIXES = Set.of("10", "15", "17", "20");
    private static final Set<String> LEGAL_STOP_WORDS =
            Set.of("SAC", "S.A.C", "SA", "S.A", "SRL", "EIRL", "E.I.R.L", "DE", "DEL", "LA", "EL", "Y");

    private VerificationModels() {}

    public static String normalizeText(String raw) {
        if (raw == null) return "";
        String noAccents =
                Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return noAccents
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    public static String normalizeAddress(String address, String district) {
        String a = normalizeText(address);
        String d = normalizeText(district);
        if (a.isBlank()) return null;
        return d.isBlank() ? a : (a + " | " + d);
    }

    public static boolean isValidPeruvianDni(String dni) {
        return dni != null && dni.trim().matches("^\\d{8}$");
    }

    public static boolean isValidPeruvianRuc(String ruc) {
        if (ruc == null) return false;
        String clean = ruc.trim();
        if (!clean.matches("^\\d{11}$")) return false;
        if (!VALID_RUC_PREFIXES.contains(clean.substring(0, 2))) return false;
        int sum = 0;
        for (int i = 0; i < 10; i++) {
            sum += (clean.charAt(i) - '0') * RUC_WEIGHTS[i];
        }
        int expected = 11 - (sum % 11);
        if (expected == 10) expected = 0;
        else if (expected == 11) expected = 1;
        return (clean.charAt(10) - '0') == expected;
    }

    public static boolean holderMatchesIdentity(
            String tipoTitular,
            String dni,
            String nombres,
            String ruc,
            String razonSocial,
            String holderDoc,
            String holderName) {
        String cleanDoc = holderDoc == null ? "" : holderDoc.replaceAll("\\D", "");
        String cleanHolderName = holderName == null ? "" : holderName.trim();
        if (cleanDoc.isBlank() || cleanHolderName.length() < 3) {
            return false;
        }

        boolean isEmpresa = "EMPRESA".equalsIgnoreCase(tipoTitular);
        boolean docMatches;
        String referenceName;

        if (isEmpresa) {
            docMatches = ruc != null && !ruc.isBlank() && ruc.trim().equals(cleanDoc);
            referenceName = razonSocial;
        } else {
            boolean matchesDni = dni != null && !dni.isBlank() && dni.trim().equals(cleanDoc);
            boolean matchesPersonalRuc =
                    ruc != null && ruc.trim().startsWith("10") && ruc.trim().equals(cleanDoc);
            docMatches = matchesDni || matchesPersonalRuc;
            referenceName = nombres;
        }

        if (!docMatches || referenceName == null || referenceName.isBlank()) {
            return false;
        }

        Set<String> refTokens = significantTokens(referenceName);
        Set<String> holderTokens = significantTokens(cleanHolderName);
        if (refTokens.isEmpty() || holderTokens.isEmpty()) {
            return false;
        }

        long matched = holderTokens.stream().filter(refTokens::contains).count();
        long required = Math.min(2, refTokens.size());
        return matched >= required;
    }

    private static Set<String> significantTokens(String raw) {
        return Arrays.stream(normalizeText(raw).split(" "))
                .map(String::trim)
                .filter(t -> t.length() >= 2)
                .filter(t -> !LEGAL_STOP_WORDS.contains(t.toUpperCase(Locale.ROOT)))
                .collect(Collectors.toSet());
    }

    public static int haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        final double R = 6_371_000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a =
                Math.sin(dLat / 2) * Math.sin(dLat / 2)
                        + Math.cos(Math.toRadians(lat1))
                                * Math.cos(Math.toRadians(lat2))
                                * Math.sin(dLon / 2)
                                * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return (int) Math.round(R * c);
    }

    public static String maskAccount(String raw) {
        if (raw == null) return null;
        String clean = raw.replaceAll("\\s+", "");
        if (clean.isEmpty()) return null;
        if (clean.length() <= 4) return "****" + clean;
        return "****" + clean.substring(clean.length() - 4);
    }

    public record OwnerVerificationDto(
            UUID id,
            UUID userId,
            Integer venueId,
            String status,
            int currentStep,
            String tipoTitular,
            String dni,
            String nombresCompletos,
            String ruc,
            String razonSocial,
            String rucEstadoSunat,
            String rucCondicionSunat,
            String rucActividadEconomica,
            boolean reniecValidado,
            boolean sunatValidado,
            String telefonoContacto,
            boolean telefonoVerificado,
            String correoContacto,
            boolean correoVerificado,
            UUID archivoDniFrente,
            UUID archivoDniReverso,
            UUID archivoSelfieDni,
            String tipoDocumentoLocal,
            UUID archivoDocumentoLocal,
            String nombreSede,
            String direccionDeclarada,
            String distritoDeclarado,
            Double latitudDeclarada,
            Double longitudDeclarada,
            String googleMapsUrl,
            String codigoFotoUnico,
            UUID archivoFotoConCodigo,
            UUID archivoFotoCanchaGps,
            Integer gpsDistanciaMetros,
            Boolean gpsDentroTolerancia,
            Instant videollamadaFecha,
            String videollamadaEnlace,
            String videollamadaEstado,
            String visitaPresencialEstado,
            String visitaPresencialNotas,
            String metodoCobro,
            String bancoNombre,
            String cuentaMasked,
            String yapeTelefono,
            String titularCobroNombre,
            String titularCobroDocumento,
            boolean titularCoincide,
            boolean declaracionJuradaAceptada,
            String declaracionJuradaVersion,
            Instant declaracionJuradaAceptadaEn,
            boolean enDisputaDireccion,
            boolean checklistCapa1Identidad,
            boolean checklistCapa2Local,
            boolean checklistCapa3Cancha,
            boolean checklistCapa4Cobro,
            boolean checklistCapa5Jurada,
            String motivoDecision,
            Instant revisadoEn,
            Instant proximaReverificacionEn,
            Instant createdAt,
            Instant updatedAt) {}

    public record SaveDraftRequest(
            Integer currentStep,
            String tipoTitular,
            String dni,
            String nombresCompletos,
            String ruc,
            String razonSocial,
            String rucActividadEconomica,
            String telefonoContacto,
            String correoContacto,
            UUID archivoDniFrente,
            UUID archivoDniReverso,
            UUID archivoSelfieDni,
            String tipoDocumentoLocal,
            UUID archivoDocumentoLocal,
            String nombreSede,
            String direccionDeclarada,
            String distritoDeclarado,
            Double latitudDeclarada,
            Double longitudDeclarada,
            String googleMapsUrl,
            UUID archivoFotoConCodigo,
            UUID archivoFotoCanchaGps,
            Instant videollamadaFecha,
            String metodoCobro,
            String bancoNombre,
            String cuentaOCciRaw,
            String yapeTelefono,
            String titularCobroNombre,
            String titularCobroDocumento,
            Boolean declaracionJuradaAceptada) {}

    public record SendOtpRequest(String channel, String destination) {}

    public record SendOtpResponse(
            boolean sent,
            String channel,
            String destinationMasked,
            Instant expiresAt,
            String devPreviewCode,
            String notice) {}

    public record VerifyOtpRequest(String channel, String code) {}

    public record IdentityLookupResponse(
            boolean configured,
            String provider,
            String status,
            boolean dniFormatValid,
            boolean rucFormatValid,
            Boolean reniecMatch,
            Boolean sunatActiveHabido,
            String registeredNameOrBusiness,
            String sunatEstado,
            String sunatCondicion,
            String sunatActividad,
            String message) {}

    public record AdminReviewUpdateRequest(
            Boolean checklistCapa1Identidad,
            Boolean checklistCapa2Local,
            Boolean checklistCapa3Cancha,
            Boolean checklistCapa4Cobro,
            Boolean checklistCapa5Jurada,
            Instant videollamadaFecha,
            String videollamadaEnlace,
            String videollamadaEstado,
            String visitaPresencialEstado,
            String visitaPresencialNotas,
            Boolean rucEstadoActivoHabidoManual) {}

    public record DecisionRequest(String reason, Boolean resolveDispute) {}

    public record DecisionHistoryDto(
            long id,
            UUID applicationId,
            UUID actorId,
            String actorRole,
            String action,
            String previousStatus,
            String newStatus,
            String reason,
            Instant createdAt) {}

    public record AdminDetailDto(
            OwnerVerificationDto application,
            List<DecisionHistoryDto> history) {}

    public record BookingProblemReportRequest(String reasonCode, String description) {}

    public record BookingProblemReportDto(
            UUID id,
            int bookingId,
            UUID playerId,
            int venueId,
            String venueName,
            String bookingDate,
            String bookingSlot,
            double paidAmount,
            String reasonCode,
            String description,
            String status,
            String resolutionNotes,
            Instant resolvedAt,
            Instant createdAt) {}

    public record ResolveProblemRequest(boolean approveRefund, String notes) {}

    public record HeldPayoutDto(
            UUID id,
            int bookingId,
            int venueId,
            String venueName,
            UUID ownerId,
            double grossAmount,
            double netOwnerAmount,
            Instant matchEndAt,
            Instant releasableFrom,
            boolean newVenueRule,
            String status,
            Instant releasedAt,
            String blockReason) {}
}
