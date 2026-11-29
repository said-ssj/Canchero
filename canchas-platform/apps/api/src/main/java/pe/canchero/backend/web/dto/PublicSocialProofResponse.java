package pe.canchero.backend.web.dto;

import java.util.List;

public record PublicSocialProofResponse(
        String stage,
        int verifiedVenues,
        int verifiedCourts,
        int verifiedVenuesLima,
        int verifiedCourtsLima,
        int completedBookings,
        int registeredPlayers,
        int verifiedReviews,
        List<PublicTestimonialDto> testimonials) {
}
