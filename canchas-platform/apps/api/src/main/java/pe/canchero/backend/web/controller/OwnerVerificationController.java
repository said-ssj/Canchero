package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.canchero.backend.service.LoginIpLimiter;
import pe.canchero.backend.service.files.FileDomainModels.SignedUrlResponse;
import pe.canchero.backend.service.verification.OwnerVerificationService;
import pe.canchero.backend.service.verification.VerificationModels.AdminDetailDto;
import pe.canchero.backend.service.verification.VerificationModels.AdminReviewUpdateRequest;
import pe.canchero.backend.service.verification.VerificationModels.DecisionRequest;
import pe.canchero.backend.service.verification.VerificationModels.IdentityLookupResponse;
import pe.canchero.backend.service.verification.VerificationModels.OwnerVerificationDto;
import pe.canchero.backend.service.verification.VerificationModels.SaveDraftRequest;
import pe.canchero.backend.service.verification.VerificationModels.SendOtpRequest;
import pe.canchero.backend.service.verification.VerificationModels.SendOtpResponse;
import pe.canchero.backend.service.verification.VerificationModels.VerifyOtpRequest;
import pe.canchero.backend.web.dto.AuthUserDto;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/owner-verification")
public class OwnerVerificationController {

    private final OwnerVerificationService verification;

    public OwnerVerificationController(OwnerVerificationService verification) {
        this.verification = verification;
    }

    @GetMapping("/me")
    public ResponseEntity<OwnerVerificationDto> myActiveDraft(
            @RequestAttribute("auth.user") AuthUserDto user, HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.getOrCreateActiveDraft(user, LoginIpLimiter.clientIp(http)));
    }

    @GetMapping("/my-list")
    public ResponseEntity<List<OwnerVerificationDto>> myApplications(
            @RequestAttribute("auth.user") AuthUserDto user) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.listMyApplications(user));
    }

    @PutMapping("/{id}/draft")
    public ResponseEntity<OwnerVerificationDto> saveDraft(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @RequestBody SaveDraftRequest request,
            HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.saveDraft(user, LoginIpLimiter.clientIp(http), id, request));
    }

    @PostMapping("/{id}/otp/send")
    public ResponseEntity<SendOtpResponse> sendOtp(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @RequestBody SendOtpRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.sendContactOtp(user, id, request.channel(), request.destination()));
    }

    @PostMapping("/{id}/otp/verify")
    public ResponseEntity<OwnerVerificationDto> verifyOtp(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @RequestBody VerifyOtpRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.verifyContactOtp(user, id, request.channel(), request.code()));
    }

    @PostMapping("/{id}/lookup-identity")
    public ResponseEntity<IdentityLookupResponse> lookupIdentity(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.lookupIdentity(user, LoginIpLimiter.clientIp(http), id));
    }

    @PostMapping("/{id}/submit")
    public ResponseEntity<OwnerVerificationDto> submit(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.submitForReview(user, LoginIpLimiter.clientIp(http), id));
    }

    // ==================== ADMINISTRACIÓN (SOLO SUPERADMIN) ====================

    @GetMapping("/admin/queue")
    public ResponseEntity<List<OwnerVerificationDto>> adminQueue(
            @RequestAttribute("auth.user") AuthUserDto admin,
            @RequestParam(name = "status", defaultValue = "ALL") String status) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.listAdminQueue(admin, status));
    }

    @GetMapping("/admin/{id}")
    public ResponseEntity<AdminDetailDto> adminDetail(
            @RequestAttribute("auth.user") AuthUserDto admin, @PathVariable UUID id) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.getAdminDetail(admin, id));
    }

    @PutMapping("/admin/{id}/review")
    public ResponseEntity<OwnerVerificationDto> updateReview(
            @RequestAttribute("auth.user") AuthUserDto admin,
            @PathVariable UUID id,
            @RequestBody AdminReviewUpdateRequest request,
            HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(verification.updateAdminReview(admin, LoginIpLimiter.clientIp(http), id, request));
    }

    @PostMapping("/admin/{id}/approve")
    public ResponseEntity<OwnerVerificationDto> approve(
            @RequestAttribute("auth.user") AuthUserDto admin,
            @PathVariable UUID id,
            @RequestBody(required = false) DecisionRequest request,
            HttpServletRequest http) {
        String reason = request == null ? null : request.reason();
        boolean resolveDispute = request != null && Boolean.TRUE.equals(request.resolveDispute());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        verification.approveApplication(
                                admin, LoginIpLimiter.clientIp(http), id, reason, resolveDispute));
    }

    @PostMapping("/admin/{id}/reject")
    public ResponseEntity<OwnerVerificationDto> reject(
            @RequestAttribute("auth.user") AuthUserDto admin,
            @PathVariable UUID id,
            @RequestBody DecisionRequest request,
            HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        verification.rejectApplication(
                                admin,
                                LoginIpLimiter.clientIp(http),
                                id,
                                request == null ? null : request.reason()));
    }

    @PostMapping("/admin/{id}/suspend")
    public ResponseEntity<OwnerVerificationDto> suspend(
            @RequestAttribute("auth.user") AuthUserDto admin,
            @PathVariable UUID id,
            @RequestBody DecisionRequest request,
            HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        verification.suspendApplication(
                                admin,
                                LoginIpLimiter.clientIp(http),
                                id,
                                request == null ? null : request.reason()));
    }

    @PostMapping("/admin/{id}/documents/{fileId}/viewer-url")
    public ResponseEntity<SignedUrlResponse> documentViewerUrl(
            @RequestAttribute("auth.user") AuthUserDto admin,
            @PathVariable UUID id,
            @PathVariable UUID fileId,
            HttpServletRequest http) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        verification.issueAdminDocumentViewerUrl(
                                admin,
                                LoginIpLimiter.clientIp(http),
                                http.getHeader("User-Agent"),
                                id,
                                fileId));
    }
}
