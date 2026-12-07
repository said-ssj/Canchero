package pe.canchero.backend.web.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.ChatService;
import pe.canchero.backend.web.dto.AuthUserDto;
import pe.canchero.backend.web.dto.ErrorResponse;

import java.util.*;

@RestController
@RequestMapping("/api/chat")
public class ChatController {
    private final ChatService service;

    public ChatController(ChatService service) {
        this.service = service;
    }

    @ModelAttribute
    public void privateResponses(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Pragma", "no-cache");
    }

    public record OpenRequest(UUID peerId) {}

    public record SendRequest(String text, UUID requestId, List<UUID> attachmentIds) {}

    public record ReadRequest(long through) {}

    public record ReportRequest(String reason, String category, boolean block) {}

    public record PreferencesRequest(boolean readReceiptsEnabled) {}

    @GetMapping("/contacts")
    public List<ChatService.Contact> contacts(
            @RequestAttribute("auth.user") AuthUserDto user,
            @RequestParam(defaultValue = "") String q) {
        return service.contacts(user, q);
    }

    @PostMapping("/conversations/{id}/accept")
    public ChatService.Conversation accept(
            @RequestAttribute("auth.user") AuthUserDto user, @PathVariable UUID id) {
        return service.accept(user, id);
    }

    @GetMapping("/conversations")
    public List<ChatService.Conversation> list(@RequestAttribute("auth.user") AuthUserDto user) {
        return service.list(user);
    }

    @PostMapping("/conversations")
    public ChatService.Conversation open(
            @RequestAttribute("auth.user") AuthUserDto user, @RequestBody OpenRequest request) {
        if (request.peerId() == null)
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Elige a otra persona");
        return service.open(user, request.peerId());
    }

    @GetMapping("/conversations/{id}/messages")
    public ChatService.MessagePage messages(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @RequestParam(required = false) Long before,
            @RequestParam(required = false) Long after) {
        return service.messages(user, id, before, after);
    }

    @PostMapping("/conversations/{id}/messages")
    public ChatService.Message send(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @RequestBody SendRequest request) {
        if (request.attachmentIds() == null || request.attachmentIds().isEmpty()) {
            return service.send(user, id, request.text(), request.requestId());
        }
        return service.send(user, id, request.text(), request.requestId(), request.attachmentIds());
    }

    @PutMapping("/conversations/{id}/read")
    public void read(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @RequestBody ReadRequest request) {
        service.read(user, id, request.through());
    }

    @DeleteMapping("/conversations/{id}/messages/{messageId}")
    public Map<String, Object> deleteMessage(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @PathVariable long messageId,
            @RequestParam(defaultValue = "me") String scope,
            HttpServletRequest httpRequest) {
        if ("everyone".equalsIgnoreCase(scope)) {
            ChatService.Message updated =
                    service.deleteForEveryone(
                            user,
                            id,
                            messageId,
                            resolveClientIp(httpRequest),
                            httpRequest.getHeader("User-Agent"));
            return Map.of("scope", "everyone", "message", updated);
        }
        if (!"me".equalsIgnoreCase(scope)) {
            throw new ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Alcance de eliminación inválido");
        }
        service.deleteForMe(user, id, messageId);
        return Map.of("scope", "me", "messageId", String.valueOf(messageId));
    }

    @GetMapping("/conversations/{id}/messages/{messageId}/info")
    public ChatService.MessageInfo messageInfo(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @PathVariable long messageId) {
        return service.messageInfo(user, id, messageId);
    }

    @GetMapping("/preferences")
    public ChatService.ChatPreferences getPreferences(
            @RequestAttribute("auth.user") AuthUserDto user) {
        return service.getPreferences(user);
    }

    @PutMapping("/preferences")
    public ChatService.ChatPreferences updatePreferences(
            @RequestAttribute("auth.user") AuthUserDto user,
            @RequestBody PreferencesRequest request) {
        return service.updatePreferences(user, request.readReceiptsEnabled());
    }

    @PostMapping("/conversations/{id}/reports")
    public void report(
            @RequestAttribute("auth.user") AuthUserDto user,
            @PathVariable UUID id,
            @RequestBody ReportRequest request) {
        service.report(
                user,
                id,
                request.category() == null ? "otros" : request.category(),
                request.reason(),
                request.block());
    }

    @GetMapping("/users/{id}/relationship")
    public Map<String, Boolean> relationship(
            @RequestAttribute("auth.user") AuthUserDto user, @PathVariable UUID id) {
        return service.relationship(user, id);
    }

    @PutMapping("/users/{id}/block")
    public void block(@RequestAttribute("auth.user") AuthUserDto user, @PathVariable UUID id) {
        service.block(user, id, true);
    }

    @DeleteMapping("/users/{id}/block")
    public void unblock(@RequestAttribute("auth.user") AuthUserDto user, @PathVariable UUID id) {
        service.block(user, id, false);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> handleResponseStatus(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode())
                .cacheControl(CacheControl.noStore())
                .body(new ErrorResponse(ex.getReason()));
    }

    private static String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
