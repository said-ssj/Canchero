package pe.canchero.backend.web.dto;

import java.util.List;

public record ReviewEligibilityResponse(
        boolean canReview,
        List<EligibleBookingDto> eligibleBookings,
        String reason) {

    public record EligibleBookingDto(
            String bookingId,
            Integer courtId,
            String courtName,
            String fecha,
            String horario) {
    }
}
