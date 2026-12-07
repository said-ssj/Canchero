package pe.canchero.backend.service;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static pe.canchero.backend.it.PostgresTestSupport.*;
/** Proveedor simulado y PostgreSQL desechable: nunca genera cobros externos. */
class MercadoPagoCardPostgresTest {
 final MercadoPagoPostgresTest f=new MercadoPagoPostgresTest();
 MercadoPagoCardService cards;
 @BeforeEach void setup() throws Exception {
  f.setup();Path root=Path.of(System.getProperty("user.dir")).toAbsolutePath();
  while(root!=null&&!Files.exists(root.resolve("supabase/migrations/20261126055504_mercadopago_card_brick.sql")))root=root.getParent();
  assertNotNull(root);f.jdbc.execute(Files.readString(root.resolve("supabase/migrations/20261126055504_mercadopago_card_brick.sql")));
  when(f.client.account()).thenReturn(f.json.readTree("{\"id\":123456,\"site_id\":\"MPE\",\"tags\":[\"test_user\"]}"));
  cards=new MercadoPagoCardService(f.jdbc,f.service,f.client,f.settings,f.manager,"unit-test-public-key",f.clock);
 }
 UUID prepare(){return cards.prepare(f.request("card-operation-1",2),PLAYER_1).reservation().id();}
 MercadoPagoCardService.CardRequest request(UUID attempt){return new MercadoPagoCardService.CardRequest(attempt,"unit-test-token-123456789","visa","123",1,new MercadoPagoCardService.Payer("buyer@example.com",new MercadoPagoCardService.Identification("DNI","12345678")));}
 void payment(UUID root,String status){var p=f.payment(root,"10001");p.put("status",status);when(f.client.payment("10001")).thenReturn(p);when(f.client.createCardPayment(anyMap(),anyString())).thenReturn(p);}
 @Test void preparesWithoutRedirectOrPayment(){
  UUID root=prepare();var s=cards.session(root,PLAYER_1);assertEquals("new",s.status());assertNull(s.reservation().passToken());
  verify(f.client,never()).preference(anyMap());verify(f.client,never()).createCardPayment(anyMap(),anyString());
  assertEquals("card",f.jdbc.queryForObject("select modalidad from mp_checkout where id=?",String.class,root));
  assertFalse(request(UUID.randomUUID()).toString().contains("token-123"));
 }
 @Test void approvedUsesTrustedAmountAndOneQr(){
  UUID root=prepare(),attempt=UUID.randomUUID();payment(root,"approved");
  var result=cards.pay(root,request(attempt),PLAYER_1);assertEquals("aprobado",result.reservation().estado());assertNotNull(result.reservation().passToken());
  cards.pay(root,request(attempt),PLAYER_1);
  ArgumentCaptor<Map<String,Object>> body=ArgumentCaptor.forClass(Map.class);verify(f.client,times(1)).createCardPayment(body.capture(),eq(attempt.toString()));
  assertEquals(90,((java.math.BigDecimal)body.getValue().get("transaction_amount")).intValue());assertEquals(root.toString(),body.getValue().get("external_reference"));
  assertEquals(1,f.jdbc.queryForObject("select count(*) from pago_reserva",Integer.class));assertEquals(1,f.jdbc.queryForObject("select count(*) from reserva_acceso",Integer.class));
  assertFalse(f.jdbc.queryForMap("select * from mp_intento_tarjeta").toString().contains("unit-test-token"));
 }
 @Test void pendingDoesNotIssueQrOrAllowAnotherAttempt(){
  UUID root=prepare();payment(root,"pending");assertNull(cards.pay(root,request(UUID.randomUUID()),PLAYER_1).reservation().passToken());
  assertThrows(ResponseStatusException.class,()->cards.pay(root,request(UUID.randomUUID()),PLAYER_1));verify(f.client,times(1)).createCardPayment(anyMap(),anyString());
 }
 @Test void otherUserCannotPayOrRead(){
  UUID root=prepare();assertThrows(ResponseStatusException.class,()->cards.pay(root,request(UUID.randomUUID()),PLAYER_2));assertThrows(ResponseStatusException.class,()->cards.session(root,PLAYER_2));verify(f.client,never()).createCardPayment(anyMap(),anyString());
 }
 @Test void rejectedAllowsNewAttempt(){
  UUID root=prepare();payment(root,"rejected");assertEquals("rechazado",cards.pay(root,request(UUID.randomUUID()),PLAYER_1).status());
  var p=f.payment(root,"10002");when(f.client.createCardPayment(anyMap(),anyString())).thenReturn(p);when(f.client.payment("10002")).thenReturn(p);
  assertEquals("aprobado",cards.pay(root,request(UUID.randomUUID()),PLAYER_1).reservation().estado());
 }
 @Test void lostResponseRecoversWithoutAnotherPost(){
  UUID root=prepare(),attempt=UUID.randomUUID();when(f.client.createCardPayment(anyMap(),anyString())).thenThrow(new ResponseStatusException(HttpStatus.BAD_GATEWAY));
  assertEquals("uncertain",cards.pay(root,request(attempt),PLAYER_1).status());var p=f.payment(root,"10001");p.putObject("metadata").put("canchero_attempt_id",attempt.toString());
  when(f.client.findCardPayments(root)).thenReturn(f.json.createObjectNode().set("results",f.json.createArrayNode().add(p)));when(f.client.payment("10001")).thenReturn(p);
  assertEquals("aprobado",cards.session(root,PLAYER_1).reservation().estado());verify(f.client,times(1)).createCardPayment(anyMap(),anyString());
 }
 @Test void realSellerCannotEvenHold() throws Exception {
  when(f.client.account()).thenReturn(f.json.readTree("{\"id\":123456,\"site_id\":\"MPE\",\"tags\":[]}"));assertThrows(ResponseStatusException.class,this::prepare);assertEquals(0,f.jdbc.queryForObject("select count(*) from reserva",Integer.class));
 }
 @Test void wrongAmountNeverConfirms(){
  UUID root=prepare();payment(root,"approved");var p=f.payment(root,"10001");p.put("transaction_amount",1);when(f.client.payment("10001")).thenReturn(p);
  assertThrows(ResponseStatusException.class,()->cards.pay(root,request(UUID.randomUUID()),PLAYER_1));assertNull(f.service.state(root,PLAYER_1).passToken());
 }
 @Test void changedPayloadCannotReuseAttempt(){
  UUID root=prepare(),attempt=UUID.randomUUID();payment(root,"pending");cards.pay(root,request(attempt),PLAYER_1);
  var changed=new MercadoPagoCardService.CardRequest(attempt,"another-token-123456789","visa","123",1,request(attempt).payer());assertThrows(ResponseStatusException.class,()->cards.pay(root,changed,PLAYER_1));verify(f.client,times(1)).createCardPayment(anyMap(),anyString());
 }
 @Test void missingPublicKeyDisablesForm(){var disabled=new MercadoPagoCardService(f.jdbc,f.service,f.client,f.settings,f.manager,"",f.clock);assertFalse(disabled.config().available());assertEquals("",disabled.config().publicKey());}

 @Test void oneChargeForSeveralDaysProducesPassForEachBlock(){
  UUID root=cards.prepare(f.multi("card-many-days"),PLAYER_1).reservation().id();var p=f.multiPayment(root);
  when(f.client.createCardPayment(anyMap(),anyString())).thenReturn(p);when(f.client.payment("20001")).thenReturn(p);
  var result=cards.pay(root,request(UUID.randomUUID()),PLAYER_1);
  assertEquals("aprobado",result.reservation().estado());assertEquals(2,result.reservation().bloques().size());
  assertEquals(2,f.jdbc.queryForObject("select count(*) from reserva_acceso where max_ingresos=2",Integer.class));
  ArgumentCaptor<Map<String,Object>> body=ArgumentCaptor.forClass(Map.class);verify(f.client,times(1)).createCardPayment(body.capture(),anyString());
  assertEquals(270,((java.math.BigDecimal)body.getValue().get("transaction_amount")).intValue());
 }
 @Test void privateAttemptsCannotBeReadByBrowserRoles(){
  assertFalse(f.jdbc.queryForObject("select has_table_privilege('anon','public.mp_intento_tarjeta','SELECT')",Boolean.class));
  assertFalse(f.jdbc.queryForObject("select has_table_privilege('authenticated','public.mp_intento_tarjeta','SELECT')",Boolean.class));
  assertTrue(f.jdbc.queryForObject("select relrowsecurity from pg_class where oid='public.mp_intento_tarjeta'::regclass",Boolean.class));
 }
 @Test void concurrentDifferentAttemptsSendOnlyOnePayment() throws Exception {
  UUID root=prepare();payment(root,"pending");
  var latch=new java.util.concurrent.CountDownLatch(1);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  try {
   var a=pool.submit(()->{latch.await();try{cards.pay(root,request(UUID.randomUUID()),PLAYER_1);return true;}catch(ResponseStatusException e){return false;}});
   var b=pool.submit(()->{latch.await();try{cards.pay(root,request(UUID.randomUUID()),PLAYER_1);return true;}catch(ResponseStatusException e){return false;}});
   latch.countDown();assertNotEquals(a.get(10,java.util.concurrent.TimeUnit.SECONDS),b.get(10,java.util.concurrent.TimeUnit.SECONDS));
   verify(f.client,times(1)).createCardPayment(anyMap(),anyString());
  } finally {pool.shutdownNow();}
 }
 @Test void explicitProviderRejectionDoesNotLockReservationOrRetryTheSameAttempt() {
  UUID root=prepare(), attempt=UUID.randomUUID();
  when(f.client.createCardPayment(anyMap(),anyString())).thenThrow(new MercadoPagoClient.CardRequestRejected(400));
  assertThrows(MercadoPagoClient.CardRequestRejected.class,()->cards.pay(root,request(attempt),PLAYER_1));
  assertEquals("rechazado",cards.session(root,PLAYER_1).status());
  assertNull(f.service.state(root,PLAYER_1).passToken());
  assertThrows(MercadoPagoClient.CardRequestRejected.class,()->cards.pay(root,request(attempt),PLAYER_1));
  verify(f.client,times(1)).createCardPayment(anyMap(),anyString());
  reset(f.client);
  payment(root,"approved");
  assertEquals("aprobado",cards.pay(root,request(UUID.randomUUID()),PLAYER_1).reservation().estado());
 }
}
