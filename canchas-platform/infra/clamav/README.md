# Antivirus privado para los adjuntos de Canchero

La API debe conservar el escaneo obligatorio antes de publicar imágenes o permitir descargar documentos. Un escáner ausente devuelve 503: no se reemplaza por un resultado de archivo limpio.

## Presupuesto del proyecto: sin servicios de pago

El responsable del proyecto descartó contratar alojamiento de pago el 03/12/2026. No crear servicios privados, discos ni suscripciones de pago para activar las cargas.

La alternativa verificada sin costo de alojamiento es ejecutar ClamAV en la laptop con Docker Desktop. Se comprobó la detección EICAR y una carga completa de imagen por la API local, con almacenamiento privado, descarga autorizada y eliminación del archivo de comprobación.

Esto habilita el entorno local. Para la web pública todavía hace falta conectar Render con un escáner accesible mediante un transporte autenticado y cifrado. No exponer el puerto TCP 3310 a Internet. Usar la laptop para ese propósito requiere mantenerla encendida y preparar esa conexión; todavía no está implementada.

Hugging Face CPU Basic no se considera una solución gratuita disponible: aunque el hardware no tenga cargo por hora, la documentación actual exige una suscripción para crear Spaces Docker o Gradio. No contratarla.

## Referencia técnica de alojamiento (no autorizada para contratar)

- Imagen: `infra/clamav/Dockerfile`, digest oficial fijado y usado también en local.
- Tipo de servicio: **Private Service**, nunca Web Service público ni Background Worker.
- Nombre propuesto: `canchero-clamav`.
- Render: mismo workspace de `canchero-api` y región Oregon.
- Puerto TCP: 3310. Sin URL pública y sin apertura pública de clamd.
- Mantener el comando y el healthcheck de la imagen oficial. La primera carga de firmas puede tardar varios minutos.
- Memoria recomendada para alojar el motor: 4 GB. ClamAV documenta un mínimo de 3 GiB; 512 MB o 2 GB no satisfacen ese mínimo.
- Render `2c-4g` (legacy `pro`): USD 85/mes según la tarifa consultada el 03/12/2026, antes de impuestos, disco u otros consumos. No se ha contratado este servicio. Un servidor existente con recursos suficientes puede ser otra opción.

Una vez creado y saludable, copiar el host privado real de Render a `canchero-api`:

```dotenv
FILES_AV_MODE=clamav
CLAMAV_HOST=<host-privado-real-del-servicio>
CLAMAV_PORT=3310
CLAMAV_TIMEOUT_MS=15000
```

No escribir `localhost` ni `127.0.0.1` en Render para apuntar a la laptop. No modificar la clave AES, las firmas JWT ni las credenciales de pagos al conectar el escáner.

El disco persistente para `/var/lib/clamav` es opcional y tiene costo adicional; la imagen fijada ya incluye firmas iniciales y FreshClam las actualiza. Confirmar que las actualizaciones funcionan antes de usar el escáner en producción.

## Verificación

1. Consultar `PING`: debe responder `PONG`.
2. Un archivo limpio debe responder `stream: OK`; EICAR debe responder `FOUND`.
3. Subir una imagen y un PDF propios en el flujo de la API: deben finalizar como `limpio` y poder descargarse con autorización.
4. Desconectar el escáner debe producir un error visible y permitir reintentar, sin aprobar el adjunto ni descartar el texto del mensaje.
5. Confirmar que un usuario ajeno no puede descargar los archivos y que KYC continúa privado y cifrado.

## Desarrollo local

Ejecutar `scripts/start-clamav.ps1` con Docker Desktop iniciado. El Compose existente publica exclusivamente `127.0.0.1:3310`. Esperar el estado `healthy`. Mantener `FILES_AV_MODE=clamav`, `CLAMAV_HOST=127.0.0.1` solo en la configuración local.

Fuentes: [ClamAV Docker y memoria](https://docs.clamav.net/manual/Installing/Docker.html), [red privada Render](https://render.com/docs/private-network), [tarifas Render](https://render.com/pricing.md), [requisitos actuales de Hugging Face Spaces](https://huggingface.co/docs/hub/spaces-overview).
