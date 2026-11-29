# Correcciones de acceso, chat y pago

## Resultado

- Administración: la presentación local admite a todos los usuarios activos cuyo rol almacenado ya sea dueño y que aún no tengan una solicitud de verificación. Se sustituyó la excepción por UUID por `CANCHERO_LOCAL_OWNER_PREVIEW=true`. No concede roles nuevos ni superadministración y mantiene el alcance por sede. Las solicitudes existentes siguen sujetas a aprobación; una suspensión no se omite. Fuera del entorno local se conserva la verificación normal.
- Mensajes: búsqueda con columna flexible y acción compacta, límites de ancho y desplazamiento exclusivamente vertical de la bandeja. Se verificaron escritorio y móvil, sin desplazamiento horizontal de la página ni barra horizontal en la bandeja.
- Tarjeta: las rutas de usuarios usaban el guard del panel, que exigía ser dueño. Se separó `sessionGuard` de `authGuard`: tarjeta, historial, notificaciones y afiliación requieren sesión; el panel sigue exigiendo permisos de administración. La prueba cubre tanto la función del guard como su asignación en las rutas reales.
- Itinerario: una retención se identifica como Pendiente de pago y Sin confirmar, ofrece continuar el pago y no habilita QR, compartir ni copiar pases. La tarjeta lateral solo usa reservas próximas confirmadas y pagadas; no selecciona pendientes ni reservas pasadas. La ausencia de importes o estado de pago ya no se interpreta como pago aprobado. Los pases de Mercado Pago se abren en el resultado validado por servidor, aunque su código no empiece por MP.

## Evidencia de la incidencia

La reserva #921 tenía una operación de tarjeta pendiente, cero pagos y cero accesos QR. Era una retención de diez minutos, no una reserva confirmada. La lectura posterior mostró expirado, todavía con cero pagos y cero accesos. No se eliminó ni se aprobó manualmente. No se crearon nuevas reservas durante la comprobación.

Con la sesión de jugador ya abierta se consultó esa operación, se accedió a la página Pagar con tarjeta y se observaron los campos seguros de número, vencimiento, código de seguridad y titular. No se introdujeron datos ni se pulsó Pagar. Se verificó el chat sin abrir conversaciones ni enviar mensajes; el viewport se restauró. La ventana temporal sin sesión se cerró. La sesión existente quedó abierta en el itinerario.

## Validación

- Frontend: 491 pruebas en 81 archivos aprobadas. Después de corregir la selección del pase lateral, las 18 pruebas enfocadas de itinerario y guards también aprobaron.
- Backend: 64 pruebas aprobadas: 20 de autenticación, 13 de tarjetas y 31 de Mercado Pago. Usan bases locales efímeras y cliente de pagos simulado, no cargos remotos.
- Tipos, compilación y revisión de whitespace correctos. Persisten los avisos previos de presupuesto inicial y jsQR CommonJS.
- No se publicaron cambios, cambiaron roles remotos ni realizaron cobros.

## Mercado Pago Integration Review

**Scope**: security
**API detected**: Payments API
**Products detected**: CardPayment Brick; compatibilidad existente con Checkout Pro
**Files analyzed**: app.routes.ts; auth.guard.ts; checkout.ts; card-payment.ts; mercadopago-api.ts; itinerario.ts/html; MercadoPagoCardService.java; MercadoPagoService.java; MercadoPagoClient.java; MercadoPagoSettings.java; MercadoPagoController.java; MercadoPagoWebhooks.java; PaymentCrypto.java; .gitignore.

### CRITICAL
- Corregidos el guard administrativo aplicado a pagos de jugadores y la exposición visual de pases pendientes.
- No se acredita una aprobación bancaria mediante navegación, presencia en itinerario o modo de presentación.

### WARNINGS
- No se ejecutó una transacción bancaria completa ni se evaluó homologación de producción; la integración sigue en modo prueba.
- La disponibilidad del formulario también depende de la SDK externa y de su configuración. Se comprobó su renderizado real sin introducir datos.

### PASS
- El servidor solo genera token de pase después de aprobación verificada y reserva confirmada.
- La retención pendiente revisada expiró sin pago ni QR.
- La SDK de Mercado Pago mostró sus campos seguros en una sesión de jugador.
- Los cambios de presentación no alteran el estado financiero ni asignan roles en la base de datos.

### Quality Standards

Not requested for this scope. No se ejecutaron quality_checklist, quality_evaluation ni homologación.

### Security checklist (cross-cutting)

| # | Check | Status | Evidence |
|---|-------|--------|----------|
| 1 | Token privado fuera del cliente/código | PASS local | MercadoPagoSettings obtiene el token del entorno; búsqueda de tokens completos sin coincidencias en fuentes de aplicación. |
| 2 | Configuración privada ignorada por Git | PASS | git check-ignore confirmó .env.local y environment.local.ts; .gitignore mantiene ejemplos separados. |
| 3 | Validación de firma de webhook | PASS por código y pruebas | MercadoPagoWebhooks delega en PaymentCrypto.verifyWebhook, HmacSHA256 y MessageDigest.isEqual. |
| 4 | HTTPS de URLs de retorno/notificación | PASS por código | MercadoPagoSettings.configured exige HTTPS y ausencia de credenciales en URI. |
| 5 | Estado verificado en servidor | PASS | MercadoPagoCardService obtiene el pago y valida referencia, vendedor y monto; MercadoPagoService.state condiciona token a aprobación/confirmación. |
| 6 | Idempotencia | PASS | MercadoPagoClient envía X-Idempotency-Key; pruebas de tarjetas cubren repetición e intento concurrente. |
| 7 | Referencia externa | PASS | Se utiliza el UUID de checkout raíz en external_reference y se valida al conciliar. |
| 8 | Credenciales de prueba separadas del código publicado | PASS local | Configuración privada ignorada; no se desplegaron credenciales ni cambios. |
| 9 | Ausencia de sandbox_init_point | PASS por revisión de fuentes | El flujo actual usa CardPayment y /v1/payments; no se añadió ni utiliza esa URL. |

### Recommendations
- Completar una prueba autorizada del pago de principio a fin antes de considerar verificada la aprobación real del proveedor. Las comprobaciones actuales cubren renderizado y la lógica con respuestas simuladas.
- Mantener desactivadas las opciones de presentación al desplegar para usuarios reales.

**Summary**: Official quality: not requested. 9/9 security checks reviewed locally; no certificación de producción ni transacción bancaria completa.

## Implementation Report

### Verified
- [x] Acceso de jugador al formulario seguro, sin exigir rol de dueño.
- [x] QR, copia y compartir deshabilitados para retenciones sin pago; tarjeta lateral sin pase pendiente.
- [x] Retención #921 sin pagos ni accesos, posteriormente expirada.
- [x] Acceso local de todos los dueños existentes, sin promoción de jugadores ni excepción de suspensiones.
- [x] Bandeja de chat sin barra horizontal en escritorio y móvil.

### Needs attention
- [ ] Verificar una transacción completa autorizada con el proveedor; esta sesión no envió ninguna tarjeta ni orden de cobro.
- [ ] Mantener separada la configuración de presentación de cualquier despliegue público.

### Blockers (must fix before production)
- [ ] La validación realizada no acredita homologación ni funcionamiento de cobros reales. El modo de producción permanece fuera del alcance de esta corrección.

### Next steps
1. Revisar localmente la navegación y el formulario ya visibles.
2. Completar la validación del pago en el entorno de prueba con los datos oficiales del proveedor.
3. Publicar únicamente cuando el usuario lo solicite y sin opciones de presentación local.
