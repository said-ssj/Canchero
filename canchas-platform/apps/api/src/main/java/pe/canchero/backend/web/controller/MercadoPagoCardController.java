package pe.canchero.backend.web.controller;

import java.util.UUID;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.service.*;
import pe.canchero.backend.web.dto.*;

@RestController
@RequestMapping("/api/payments/mercadopago/cards")
public class MercadoPagoCardController {
    private final MercadoPagoCardService cards;
    public MercadoPagoCardController(MercadoPagoCardService cards){this.cards=cards;}
    @GetMapping("/config")
    public ResponseEntity<MercadoPagoCardService.Config> config() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cards.config());
    }
    @PostMapping("/checkouts")
    public MercadoPagoCardService.Session prepare(@RequestBody MercadoPagoService.StartRequest request,@RequestAttribute("auth.user") AuthUserDto user) {
        return cards.prepare(request,user);
    }
    @GetMapping("/checkouts/{id}")
    public ResponseEntity<MercadoPagoCardService.Session> session(@PathVariable UUID id,@RequestAttribute("auth.user") AuthUserDto user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cards.session(id,user));
    }
    @PostMapping("/checkouts/{id}/pay")
    public MercadoPagoCardService.Result pay(@PathVariable UUID id,@RequestBody MercadoPagoCardService.CardRequest input,@RequestAttribute("auth.user") AuthUserDto user) {
        return cards.pay(id,input,user);
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> error(ResponseStatusException ex) {
        if (ex instanceof MercadoPagoClient.CardRequestRejected)
            return ResponseEntity.status(ex.getStatusCode()).body(java.util.Map.of("message", ex.getReason(), "paymentStatus", "not_created"));
        return ResponseEntity.status(ex.getStatusCode()).body(new ErrorResponse(ex.getReason()));
    }
}
