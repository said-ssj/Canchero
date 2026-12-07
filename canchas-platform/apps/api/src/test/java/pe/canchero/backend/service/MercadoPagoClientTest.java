package pe.canchero.backend.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.*;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class MercadoPagoClientTest {
 @Test void springCanCreateTheProductionClientWithTheTestableConstructorPresent() {
  new org.springframework.boot.test.context.runner.ApplicationContextRunner()
    .withBean(MercadoPagoSettings.class,()->mock(MercadoPagoSettings.class))
    .withBean(ObjectMapper.class,ObjectMapper::new)
    .withUserConfiguration(MercadoPagoClient.class)
    .run(context->assertNotNull(context.getBean(MercadoPagoClient.class)));
 }
 @Test void explicitRejectionsAreDistinctFromAmbiguousFailuresAndNeverExposeProviderBody() throws Exception {
  var settings=mock(MercadoPagoSettings.class);when(settings.configured()).thenReturn(true);when(settings.accessToken()).thenReturn("not-a-real-token");
  var http=mock(HttpClient.class);HttpResponse<String> response=mock(HttpResponse.class);
  when(http.send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class))).thenReturn(response);
  when(response.body()).thenReturn("{\"message\":\"private provider payload\"}");
  var client=new MercadoPagoClient(settings,new ObjectMapper(),http);
  for(int code:new int[]{400,401,403,422}) {
   when(response.statusCode()).thenReturn(code);
   var ex=assertThrows(MercadoPagoClient.CardRequestRejected.class,()->client.createCardPayment(Map.of(),"attempt"));
   assertFalse(ex.getReason().contains("private provider payload"));
  }
  when(response.statusCode()).thenReturn(400);
  when(response.body()).thenReturn("{\"message\":\"Idempotency key in use\"}");
  assertFalse(assertThrows(ResponseStatusException.class,()->client.createCardPayment(Map.of(),"attempt")) instanceof MercadoPagoClient.CardRequestRejected);
  for(int code:new int[]{408,409,429,500,502,503}) {
   when(response.statusCode()).thenReturn(code);
   var ex=assertThrows(ResponseStatusException.class,()->client.createCardPayment(Map.of(),"attempt"));
   assertFalse(ex instanceof MercadoPagoClient.CardRequestRejected);
  }
 }
}
