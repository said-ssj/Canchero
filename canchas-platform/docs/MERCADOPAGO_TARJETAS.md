# Mercado Pago — Card Payment Brick · Peru · Payments API · Java / Angular

## 1. Install

No hay dependencias nuevas. Angular carga el SDK oficial `https://sdk.mercadopago.com/js/v2` al abrir `/pago/tarjeta`. Spring usa el cliente HTTP Java existente. La seleccion activa del checkout ya no crea preferencias ni redirige al proveedor. Las operaciones antiguas de Checkout Pro conservan sus consultas y Webhooks.

## 2. Credentials

Configurar en el servidor API `MERCADOPAGO_PUBLIC_KEY` de la misma aplicacion que `MERCADOPAGO_ACCESS_TOKEN`, ademas de `MERCADOPAGO_ENABLED`, `MERCADOPAGO_COLLECTOR_ID`, `MERCADOPAGO_WEBHOOK_SECRET`, `MERCADOPAGO_PASS_SECRET`, `MERCADOPAGO_PUBLIC_URL` y `MERCADOPAGO_WEBHOOK_URL`. Ver `.env.example`; nunca subir valores privados a Git ni Vercel. La clave publica se entrega mediante una ruta autenticada con `Cache-Control: no-store`.

Panel oficial: https://www.mercadopago.com.pe/developers/panel/app

Solo pruebas: se comprueba `/users/me`, pais Peru e ID del vendedor. Se aceptan credenciales TEST o las de un vendedor marcado `test_user`; no basta con suponer que un token APP_USR es real o de prueba. Toda aprobacion debe tener `live_mode=false`.

## 3. Server code

Implementacion: `MercadoPagoCardService`, `MercadoPagoCardController`, `MercadoPagoClient` y `MercadoPagoService`.

- GET `/api/payments/mercadopago/cards/config`: disponibilidad y clave publica; sin secretos.
- POST `/api/payments/mercadopago/cards/checkouts`: valida horarios/cupos, retiene las reservas y calcula el total en PostgreSQL.
- GET `/api/payments/mercadopago/cards/checkouts/{id}`: recupera estado sin crear otro cobro.
- POST `/api/payments/mercadopago/cards/checkouts/{id}/pay`: recibe token efimero, identificador del intento, metodo y datos del pagador. No recibe numero de tarjeta ni CVV. El importe se lee de la operacion retenida.

El servidor llama POST `/v1/payments` con `X-Idempotency-Key`, referencia de la operacion y URL del Webhook. La base conserva intentos, huella, estado e ID de pago; no conserva el token ni datos del pagador. Un indice unico impide varios intentos activos para una operacion. Tras una respuesta incierta, se consulta al proveedor y se busca la referencia/metadata; no se habilita otro cobro automaticamente.

Migracion necesaria: `supabase/migrations/20261126055504_mercadopago_card_brick.sql`. Agrega `mp_checkout.modalidad` y la tabla privada `mp_intento_tarjeta` con RLS y sin permisos anon/authenticated. Aplicar la migracion revisada antes de desplegar la API. No ejecutar `db push` indiscriminadamente: el arbol contiene otras migraciones pendientes de trabajos distintos.

## 4. Client code

`card-payment.ts/html/css` muestra el total calculado por el servidor encima del formulario, con carga, errores y verificacion del estado. Los campos de tarjeta pertenecen a Mercado Pago. `onSubmit` espera la API. El controlador se desmonta al salir o cambiar tema; las consultas no reconstruyen una verificacion 3DS en curso. `statusScreen` muestra el desafio bancario si corresponde.

No se completan correos, documentos ni tarjetas automaticamente. Utilizar solo los datos vigentes publicados en la documentacion oficial de pruebas para Peru. No se ha realizado ningun cobro de proveedor como parte de esta implementacion.

## 5. Webhook receiver

Se conserva el receptor HMAC-SHA256 existente, su bandeja durable y la reconciliacion por ID de pago (`MercadoPagoWebhooks`). Tema: `payment`. Solo la consulta autenticada al proveedor y la validacion de vendedor, moneda PEN, importe, referencia y modo prueba permiten confirmar reservas y emitir sus pases QR. Volver al sitio, enviar el formulario o una notificacion sin verificar no acreditan el pago. Aprobaciones posteriores al vencimiento requieren revision.

## 6. Test

Pruebas con PostgreSQL local desechable y proveedor simulado: aprobacion/idempotencia, rechazo, pendiente, respuesta perdida, aislamiento entre cuentas, total controlado por el servidor, vendedor real bloqueado y falta de configuracion. Angular verifica la frontera del payload, navegacion, desmontaje, tema y estabilidad del desafio 3DS. Se conservan las pruebas de reservas de varios dias y QR existentes.

El validador bundled `validate-bricks-integration.mjs` solo reconoce servidores JavaScript: marca como ausentes configuracion, puerto y contrato Payments que estan implementados en Java. No equivale a una prueba de este backend. Usar las pruebas Java y revisar `application.yml` (`SERVER_PORT`/`PORT`).

Verificacion local del 26 de noviembre de 2026: migracion aplicada y registrada en Supabase de Canchero; RLS activo y lectura denegada a anon/authenticated. API local reiniciada con la clave publica de `.env.local`. Se verifico desde el navegador el recorrido autenticado hasta los campos alojados en `secure-fields.mercadopago.com`, sin enviar tarjeta ni efectuar un cobro. La retencion temporal de comprobacion vence normalmente; no es una reserva pagada.

Pendiente de publicacion: configurar la clave publica en Render junto al token correspondiente y desplegar API y web juntos. La entrega real de Webhooks y una transaccion de prueba completa todavia no fueron verificadas; ver los campos no certifica ese recorrido.

## 7. Docs

- Card Payment Brick: https://www.mercadopago.com.pe/developers/es/docs/checkout-bricks/card-payment-brick/payment-submission
- SDK oficial y ciclo de vida: https://github.com/mercadopago/sdk-js/blob/main/docs/bricks/card-payment.md
- Seguridad RLS: https://supabase.com/docs/guides/database/postgres/row-level-security
