# Correcciones de la auditoría de Canchero · 28 de noviembre de 2026

Alcance: supervisión del informe de doce fases. No se hizo commit, push ni despliegue en Render o Vercel. Se preservaron los cambios previos del repositorio.

## Cambios

- OTP: el contador de intentos fallidos se confirma al rechazar el código; la lectura bloquea la fila para serializar verificaciones concurrentes. Prueba a través del proxy transaccional de Spring, no solo llamada directa.
- Pagos: aprobar un reclamo crea `REEMBOLSO_PENDIENTE`; no registra una devolución inexistente. Un saldo que cumple su plazo pasa a `DISPONIBLE`; no acredita transferencia ni completa `liberado_en`. Una respuesta verificada de Mercado Pago confirma las devoluciones totales. Las parciales quedan en revisión, revocan el pase y conservan el horario mientras se resuelven. Se corrigieron los avisos de jugador, dueño, ayuda y administración.
- Archivos: omitir el entorno asume producción y un valor desconocido impide el arranque. Los documentos sensibles requieren AES incluso en desarrollo. Las nuevas fotos públicas pasan por la API, inspección, ClamAV, saneamiento y Storage privado; solo el contexto explícito `PUBLIC_IMAGE` tiene una URL pública. Los adjuntos privados y documentos de identidad no se exponen por esa ruta. Las fotos JPEG heredadas también se escanean y se vuelven a codificar. El perfil deja de anunciar SVG.
- Verificación: si falta el esquema no se inventan sedes verificadas. La migración tampoco acredita automáticamente las sedes activas. Las sedes existentes quedan en borrador hasta una revisión real.
- Frontend: fixtures de fechas, router, cliente Realtime y límite de adjuntos actualizadas conservando cobertura. La barra del pago con tarjeta deja de anunciar Yape y Plin.
- Caché: las fuentes incluyen una versión derivada de su SHA-256. Los recursos de nombre estable usan revalidación.

## Supabase

Se tomó un respaldo privado del esquema y datos públicos, se comprobó que `pg_restore` lo reconoce y se ensayó el lote dentro de una transacción revertida. Luego se aplicaron y registraron nueve migraciones revisadas:

- `20261125120000`: archivos seguros y buckets privados.
- `20261125160000`: verificación de dueños y saldos internos, sin autoverificación de sedes.
- `20261125200000`: adjuntos y estados del chat, sin inventar fechas históricas de entrega.
- `20261125220000`: adjuntos de publicaciones.
- `20261125230000`: suscripciones y avisos de disponibilidad.
- `20261126000000`: libro de reclamaciones.
- `20261127140000`: interés en torneos.
- `20261128053501`: estados financieros que distinguen solicitudes y confirmaciones.
- `20261128054433`: contexto limitado para imágenes públicas.

La migración de pago con tarjeta `20261126055504` ya estaba registrada y no se reaplicó. Se verificaron RLS y ausencia de permiso SELECT para los roles del navegador en las tablas protegidas. Los buckets `canchero-private-media` y `canchero-kyc-sensitive` son privados. No se cambiaron contraseñas ni claves del proyecto.

## Verificación real local

- Inicio de sesión con cuenta existente: HTTP 200.
- Configuración autenticada de tarjeta: disponible, modo prueba, clave pública presente.
- Consulta de identidad del vendedor de Mercado Pago: HTTP 200, cuenta de prueba, Perú, identificador coincidente. Solo lectura.
- Puente JWT de Realtime: HTTP 200, misma identidad, rol authenticated y duración de cinco minutos. Supabase acepta el JWT y rechaza con 403 el acceso a la tabla privada.
- PNG sintético: carga por chunks, escaneo, saneamiento y lectura pública HTTP 200. Limpieza posterior HTTP 204; la URL pasa a 404. No se usaron documentos personales.
- Build inspeccionado: ningún valor de las diez credenciales privadas configuradas se encontró en los 127 archivos de texto del frontend.
- ClamAV real: acepta texto inofensivo y detecta la firma estándar de prueba EICAR en memoria.
- Frontend: 469 pruebas aprobadas; se limita Vitest a cuatro procesos para evitar saturación y timeouts, sin aumentar plazos ni omitir pruebas. Build correcto; persisten avisos previos de presupuesto inicial (~929 kB frente a 800 kB) y CommonJS de jsQR.
- Backend: 356 pruebas en 68 clases, sin fallos, errores ni omitidas en los resultados finales. Se ejecutó la suite completa y se reejecutaron todas las clases afectadas después de las correcciones. La revisión de tipos del frontend también pasa.

## Antes de desplegar

El antivirus de esta laptop no es accesible desde Render. Allí se requiere un servicio ClamAV accesible desde la API y configurar `APP_ENVIRONMENT=production`, `FILES_STORAGE_MODE=supabase`, `FILES_AV_MODE=clamav`, `CLAMAV_HOST`, `CLAMAV_PORT`, `SUPABASE_SERVICE_ROLE_KEY`, `FILES_SIGNING_SECRET` y `FILES_SENSITIVE_ENCRYPTION_KEY`. Los secretos quedan exclusivamente en el servidor; nunca en Vercel ni en Git. La clave AES debe conservarse para poder abrir los documentos ya cifrados.

Para reiniciar el antivirus local se preparó `scripts/start-clamav.ps1` con imagen fijada por digest, firmas persistentes y puerto limitado a 127.0.0.1. Requiere Docker Desktop. El contenedor debe indicar healthy antes de subir archivos.

La API temporal de comprobación se detuvo al terminar. El contenedor local de ClamAV quedó activo.

La ejecución de devoluciones y transferencias automáticas en Mercado Pago sigue sin implementarse: aprobar una solicitud no mueve fondos. Debe tramitarse en el proveedor y conciliarse su confirmación. No se hicieron cobros, devoluciones ni transferencias reales durante la revisión. La disponibilidad local no demuestra por sí sola el recorrido bancario completo ni la configuración del despliegue remoto.
