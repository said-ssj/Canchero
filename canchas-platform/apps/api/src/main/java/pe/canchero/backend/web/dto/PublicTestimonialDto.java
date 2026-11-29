package pe.canchero.backend.web.dto;

public record PublicTestimonialDto(
        String id,
        String authorName,
        String photoUrl,
        String quote,
        String venueName,
        Integer rating) {
}
