package pe.canchero.backend.web.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.canchero.backend.service.verification.PayoutProtectionService;
import pe.canchero.backend.service.verification.VerificationModels.BookingProblemReportDto;
import pe.canchero.backend.service.verification.VerificationModels.BookingProblemReportRequest;
import pe.canchero.backend.service.verification.VerificationModels.HeldPayoutDto;
import pe.canchero.backend.service.verification.VerificationModels.ResolveProblemRequest;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/booking-protection")
public class BookingProtectionController {

    private final PayoutProtectionService payouts;

    public BookingProtectionController(PayoutProtectionService payouts) {
        this.payouts = payouts;
    }

    @PostMapping("/{bookingId}/report-problem")
    public ResponseEntity<BookingProblemReportDto> reportProblem(
            @RequestAttribute("auth.user") AuthUserDto player,
            @PathVariable int bookingId,
            @RequestBody BookingProblemReportRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(payouts.reportProblem(player, bookingId, request));
    }

    @GetMapping("/my-reports")
    public ResponseEntity<List<BookingProblemReportDto>> myReports(
            @RequestAttribute("auth.user") AuthUserDto player) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(payouts.listMyReports(player));
    }

    @GetMapping("/admin/reports")
    public ResponseEntity<List<BookingProblemReportDto>> adminReports(
            @RequestAttribute("auth.user") AuthUserDto admin) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(payouts.listAdminReports(admin));
    }

    @PostMapping("/admin/reports/{reportId}/resolve")
    public ResponseEntity<BookingProblemReportDto> resolveReport(
            @RequestAttribute("auth.user") AuthUserDto admin,
            @PathVariable UUID reportId,
            @RequestBody ResolveProblemRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(payouts.resolveProblemReport(admin, reportId, request));
    }

    @GetMapping("/admin/payouts")
    public ResponseEntity<List<HeldPayoutDto>> adminPayouts(
            @RequestAttribute("auth.user") AuthUserDto admin) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(payouts.listAdminPayouts(admin));
    }
}
