package pe.canchero.backend.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;

/** Card Payment Brick / Payments API. Solo pagos de prueba; sin datos de tarjeta durables. */
@Service
public class MercadoPagoCardService {
    public record Config(boolean available,boolean testMode,String publicKey,String integration) {}
    public record Identification(String type,String number) {
        @Override public String toString(){return "Identification[redacted]";}
    }
    public record Payer(String email,Identification identification) {
        @Override public String toString(){return "Payer[redacted]";}
    }
    public record CardRequest(UUID attemptId,String token,String paymentMethodId,String issuerId,int installments,Payer payer) {
        @Override public String toString(){return "CardRequest[redacted]";}
    }
    public record Result(String paymentId,String status,MercadoPagoService.State reservation) {}
    public record Session(MercadoPagoService.State reservation,UUID attemptId,String paymentId,String status) {}
    private final JdbcTemplate jdbc;
    private final MercadoPagoService reservations;
    private final MercadoPagoClient mp;
    private final MercadoPagoSettings settings;
    private final String publicKey;
    private final TransactionTemplate tx;
    private final Clock clock;
    private volatile Instant sellerVerifiedUntil=Instant.EPOCH;

    @Autowired
    public MercadoPagoCardService(JdbcTemplate jdbc,MercadoPagoService reservations,MercadoPagoClient mp,
            MercadoPagoSettings settings,PlatformTransactionManager manager,
            @Value("${MERCADOPAGO_PUBLIC_KEY:}") String publicKey) {
        this(jdbc,reservations,mp,settings,manager,publicKey,Clock.systemUTC());
    }
    MercadoPagoCardService(JdbcTemplate jdbc,MercadoPagoService reservations,MercadoPagoClient mp,
            MercadoPagoSettings settings,PlatformTransactionManager manager,String publicKey,Clock clock) {
        this.jdbc=jdbc;this.reservations=reservations;this.mp=mp;this.settings=settings;
        this.tx=new TransactionTemplate(manager);this.publicKey=publicKey;this.clock=clock;
    }
    public Config config() {
        boolean schema=Boolean.TRUE.equals(jdbc.queryForObject("select to_regclass('public.mp_intento_tarjeta') is not null",Boolean.class));
        boolean ready=settings.configured() && publicKey!=null && !publicKey.isBlank() && schema && reservations.available();
        return new Config(ready,true,ready?publicKey:"","cardPayment");
    }
    private void requireReady() {
        if(!config().available())throw error(HttpStatus.SERVICE_UNAVAILABLE,"El formulario de tarjeta requiere la clave publica y la migracion de pagos. No se ha realizado un cobro.");
        // Un token APP_USR puede ser de prueba o real: validar identidad del vendedor, no su prefijo.
        if(Instant.now(clock).isBefore(sellerVerifiedUntil))return;
        synchronized(this) {
            if(Instant.now(clock).isBefore(sellerVerifiedUntil))return;
            var account=mp.account();boolean test=false;
            for(var tag:account.path("tags"))if("test_user".equals(tag.asText()))test=true;
            if(!(test || settings.accessToken().startsWith("TEST-")) || !"MPE".equals(account.path("site_id").asText()) || !settings.collectorId().equals(account.path("id").asText()))
                throw error(HttpStatus.SERVICE_UNAVAILABLE,"Configura un vendedor de prueba de Peru y sus claves correspondientes. Los cobros reales no estan habilitados.");
            sellerVerifiedUntil=Instant.now(clock).plusSeconds(120);
        }
    }
    public Session prepare(MercadoPagoService.StartRequest request,AuthUserDto user) {
        requireReady();return session(reservations.prepareCard(request,user).id(),user);
    }
    public Session session(UUID id,AuthUserDto user) {
        requireReady();var state=reservations.state(id,user);
        if(state.checkoutRaiz()!=null && !id.equals(state.checkoutRaiz()))throw error(HttpStatus.BAD_REQUEST,"Usa la operacion principal del pago");
        if(!"card".equals(reservations.row(id,false).get("modalidad")))
            throw error(HttpStatus.CONFLICT,"Esta reserva se inicio con Checkout Pro. Espera su vencimiento o consulta su resultado antes de iniciar otro pago.");
        var rows=jdbc.queryForList("select * from mp_intento_tarjeta where id_checkout=? order by creado_en desc,id desc limit 1",id);
        if(rows.isEmpty())return new Session(state,null,null,"new");
        var attempt=rows.getFirst();String paymentId=(String)attempt.get("payment_id");
        if(paymentId!=null) {
            try {syncPayment((UUID)attempt.get("id"),id,paymentId);}
            catch(ResponseStatusException ex){if(ex.getStatusCode().is4xxClientError())throw ex;}
        } else if(!"rechazado".equals(attempt.get("estado"))) {
            // Resolver una respuesta perdida sin repetir el POST ni almacenar el token.
            try {
                for(JsonNode found:mp.findCardPayments(id).path("results")) {
                    if(attempt.get("id").toString().equals(found.path("metadata").path("canchero_attempt_id").asText())) {
                        paymentId=found.path("id").asText();
                        if(paymentId.matches("[0-9]{1,30}"))syncPayment((UUID)attempt.get("id"),id,paymentId);
                        else paymentId=null;
                        break;
                    }
                }
            } catch(ResponseStatusException ex){if(ex.getStatusCode().is4xxClientError())throw ex;}
        }
        attempt=jdbc.queryForMap("select * from mp_intento_tarjeta where id=?",attempt.get("id"));
        return new Session(reservations.state(id,user),(UUID)attempt.get("id"),(String)attempt.get("payment_id"),attempt.get("estado").toString());
    }
    public Result pay(UUID root,CardRequest input,AuthUserDto user) {
        requireReady();validate(input);
        var before=reservations.state(root,user);
        if(!root.equals(before.checkoutRaiz()) || !"card".equals(reservations.row(root,false).get("modalidad")))
            throw error(HttpStatus.BAD_REQUEST,"Operacion de tarjeta invalida");
        String fingerprint=PaymentCrypto.hash(settings.passSecret()+"|"+root+"|"+input.token()+"|"+input.paymentMethodId()+"|"+input.issuerId()+"|"+input.installments()+"|"+input.payer().email()+"|"+
            (input.payer().identification()==null?"":input.payer().identification().type()+":"+input.payer().identification().number()));
        Map<String,Object> attempt=tx.execute(status->{
            jdbc.queryForList("select pg_advisory_xact_lock(hashtextextended(?,0))","card:"+root);
            var existing=jdbc.queryForList("select * from mp_intento_tarjeta where id=?",input.attemptId());
            if(!existing.isEmpty()) {
                var row=existing.getFirst();
                if(!root.equals(row.get("id_checkout")) || !fingerprint.equals(row.get("huella")))
                    throw error(HttpStatus.CONFLICT,"Este intento ya corresponde a otro envio. Consulta el estado antes de pagar de nuevo.");
                return row;
            }
            var checkout=reservations.row(root,false);
            if(!before.canResume() || !"pendiente".equals(checkout.get("estado")) || !((java.sql.Timestamp)checkout.get("vence_en")).toInstant().isAfter(Instant.now(clock)))
                throw error(HttpStatus.CONFLICT,"La reserva ya no admite un nuevo pago. Consulta su resultado.");
            if(!jdbc.queryForList("select id from mp_intento_tarjeta where id_checkout=? and estado<>'rechazado'",root).isEmpty())
                throw error(HttpStatus.CONFLICT,"Hay un pago en proceso. Consulta su estado antes de volver a pagar.");
            jdbc.update("insert into mp_intento_tarjeta(id,id_checkout,huella,estado) values(?,?,?,'incierto')",input.attemptId(),root,fingerprint);
            return jdbc.queryForMap("select * from mp_intento_tarjeta where id=?",input.attemptId());
        });
        String paymentId=(String)attempt.get("payment_id");
        if (paymentId == null && "rechazado".equals(attempt.get("estado"))) {
            throw new MercadoPagoClient.CardRequestRejected(400);
        }
        if(paymentId==null) {
            Map<String,Object> payer=new LinkedHashMap<>();payer.put("email",input.payer().email());
            if(input.payer().identification()!=null)payer.put("identification",Map.of("type",input.payer().identification().type(),"number",input.payer().identification().number()));
            Map<String,Object> body=new LinkedHashMap<>();
            body.put("transaction_amount",(BigDecimal)reservations.row(root,false).get("monto"));
            body.put("token",input.token());body.put("installments",1);body.put("payment_method_id",input.paymentMethodId());
            if(input.issuerId()!=null && !input.issuerId().isBlank())body.put("issuer_id",input.issuerId());
            body.put("payer",payer);body.put("external_reference",root.toString());body.put("description","Reserva Canchero");
            body.put("notification_url",settings.webhookUrl());body.put("metadata",Map.of("canchero_attempt_id",input.attemptId().toString()));
            body.put("three_d_secure_mode","optional");
            try {
                paymentId=mp.createCardPayment(body,input.attemptId().toString()).path("id").asText();
                if(!paymentId.matches("[0-9]{1,30}"))return new Result(null,"uncertain",reservations.state(root,user));
                jdbc.update("update mp_intento_tarjeta set payment_id=?,estado='pendiente',actualizado_en=now() where id=?",paymentId,input.attemptId());
            } catch (MercadoPagoClient.CardRequestRejected ex) {
                jdbc.update("update mp_intento_tarjeta set estado='rechazado',actualizado_en=now() where id=? and payment_id is null", input.attemptId());
                throw ex;
            } catch(ResponseStatusException ex) {
                // Podria haberse creado un cobro aunque se perdiera la respuesta: mantener la exclusividad.
                return new Result(null,"uncertain",reservations.state(root,user));
            }
        }
        try {syncPayment(input.attemptId(),root,paymentId);}
        catch(ResponseStatusException ex){if(ex.getStatusCode().is4xxClientError())throw ex;}
        String local=jdbc.queryForObject("select estado from mp_intento_tarjeta where id=?",String.class,input.attemptId());
        return new Result(paymentId,local,reservations.state(root,user));
    }
    private void syncPayment(UUID attempt,UUID root,String paymentId) {
        JsonNode payment=mp.payment(paymentId);
        if(!root.toString().equals(payment.path("external_reference").asText()))throw error(HttpStatus.CONFLICT,"El pago no corresponde a esta reserva");
        reservations.reconcile(paymentId,payment);
        String status=payment.path("status").asText();
        String local="approved".equals(status)?"aprobado":Set.of("rejected","cancelled").contains(status)?"rechazado":"pendiente";
        jdbc.update("update mp_intento_tarjeta set payment_id=?,estado=?,actualizado_en=now() where id=?",paymentId,local,attempt);
    }
    private void validate(CardRequest r) {
        if(r==null || r.attemptId()==null || r.token()==null || !r.token().matches("[A-Za-z0-9_-]{16,512}")
                || !Set.of("visa","master","amex","diners").contains(r.paymentMethodId()==null?"":r.paymentMethodId()) || r.installments()!=1
                || (r.issuerId()!=null && !r.issuerId().isBlank() && !r.issuerId().matches("[0-9]{1,20}"))
                || r.payer()==null || r.payer().email()==null || r.payer().email().length()>254 || !r.payer().email().matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+"))
            throw error(HttpStatus.BAD_REQUEST,"Revisa los datos del formulario seguro y vuelve a intentarlo.");
        var doc=r.payer().identification();
        if(doc!=null && (doc.type()==null || !Set.of("DNI","C.E","RUC","Otro").contains(doc.type()) || doc.number()==null || !doc.number().matches("[A-Za-z0-9. -]{1,30}")))
            throw error(HttpStatus.BAD_REQUEST,"Revisa el documento del titular.");
    }
    private static ResponseStatusException error(HttpStatus status,String message){return new ResponseStatusException(status,message);}
}
