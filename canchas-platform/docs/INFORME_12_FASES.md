# Informe Integral de Implementación — Fases 0 a 12 (Canchero)

**Proyecto:** `canchas-platform` (`apps/web` Angular 22 + Angular Material M3 · `apps/api` Spring Boot / Java · PostgreSQL / Supabase · Vercel / Render)
**Fecha de corte:** 2026-11-28
**Alcance:** Consolidado técnico y funcional de las **12 fases ejecutadas (Fase 0 a Fase 12)**, ajustes transversales solicitados durante el proceso, elementos pendientes para salida a producción y posibles correcciones o mejoras técnicas priorizadas.

> **Nota sobre el estado del repositorio:** Todos los cambios se encuentran aplicados y verificados localmente dentro de `canchas-platform/` (sin tocar las carpetas legadas `canchero-backend/` ni `canchero-frontend/`), pendientes de `commit`/`push`, aplicación controlada de migraciones SQL en Supabase y redespliegue en Vercel y Render.

---

## 1. Resumen Ejecutivo por Fase

| Fase            | Nombre                                          | Estado                                                   | Entregables principales                                                                                                                                                                                                                                                                                                                               | Migración SQL asociada                                 |
| :-------------- | :---------------------------------------------- | :------------------------------------------------------- | :---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | :----------------------------------------------------- |
| **Fase 0**      | Auditoría Angular Material y línea base         | Completada                                               | Auditoría de 63 componentes, tema Material M3 verde/naranja (`material-theme.scss`), retiro de `azure-blue.css`, `MatSnackBar`, migración de controles clave y línea base Lighthouse (`87` Desktop / `66` Mobile).                                                                                                                                    | —                                                      |
| **Fase 1**      | Botón de Login con Google                       | Completada _(ajustada en Fase 9)_                        | Botón aislado de Google Sign-In en Login con prevención de CLS y pruebas; ajustado luego para usar `images/google-icon-logo.svg` transparente, tipografía heredada y retiro del botón _"Continuar como invitado"_.                                                                                                                                    | —                                                      |
| **Fase 2**      | Servicio de archivos seguro                     | Completada                                               | Buckets privados (`canchero-private-media`, `canchero-kyc-sensitive`), validación por magic bytes, sanitización de imágenes (EXIF/GPS), inspección PDF/DOCX sin macros, ClamAV `zINSTREAM` fail-closed, cifrado `AES-256-GCM`, URLs firmadas, auditoría y `<app-secure-file-uploader>`.                                                               | `20261125120000_servicio_archivos_seguro.sql`          |
| **Fase 3**      | Registro y verificación de dueños (anti-fraude) | Completada                                               | Wizard de 5 capas (`/registrar-sede`), panel SuperAdmin (`/admin/verificaciones`), código `CAN-XXXX`, validación GPS ≤ 250 m, bloqueo de recibos de servicios como prueba única, regla _"Una dirección, un dueño"_, retención de pagos 7 d / 24 h, _"Reportar problema"_ e insignia _"Cancha verificada"_.                                            | `20261125160000_verificacion_duenos_antifraude.sql`    |
| **Fase 4**      | Sedes destacadas (Home) y buscador rápido       | Completada                                               | `GET /api/venues/featured` y filtro real por `fecha`/`hora` en servidor, eliminación de ratings sintéticos (`4.5`/`4.6`), buscador rápido en el Hero sincronizado por URL con `/sedes` y tarjetas de sedes verificadas.                                                                                                                               | —                                                      |
| **Fase 5**      | Cómo funciona y Beneficios                      | Completada                                               | Sección de 3 pasos numerados con conectores y 6 tarjetas de beneficios veraces (Mercado Pago, cancelación gratis hasta 24 h antes, soporte vía `/ayuda`) en modo claro/oscuro y responsive.                                                                                                                                                           | —                                                      |
| **Fase 6**      | Chats (adjuntos, borrado y estados)             | Completada                                               | Hasta 5 adjuntos seguros por mensaje (Fase 2), borrado anti-carrera (`FOR UPDATE`, `409 Conflict` si ya fue visto), _"Eliminar para mí"_, `Info del mensaje` (`MatDialog`/`MatBottomSheet`), `IntersectionObserver` y confirmaciones de lectura recíprocas.                                                                                           | `20261125200000_chat_adjuntos_eliminacion_estados.sql` |
| **Transversal** | Correcciones solicitadas entre Fases 6 y 7      | Completada                                               | Selector de hora nocturna en `/admin/canchas` + SQL dinámico; exportación CSV estructurada con protección OWASP en Finanzas y Reservas; eliminación del botón _"Continuar como invitado"_.                                                                                                                                                            | —                                                      |
| **Fase 7**      | Archivos en publicaciones                       | Completada                                               | Hasta 5 adjuntos por publicación de comunidad, conversión a WebP en cliente, `srcSet` firmado (`480w`/`960w`/`1600w`), texto alternativo, edición y borrado en cascada autorizados solo al autor.                                                                                                                                                     | `20261125220000_publicaciones_adjuntos_fase7.sql`      |
| **Fase 8**      | Campanita por sede y alertas                    | Completada                                               | 5 tipos de alerta activables/desactivables individualmente, solo canal **En la app** activo, panel `/notificaciones`, agrupación anti-spam (60 min) y límite diario (8/día), conectado a eventos reales de reservas/sedes/horarios.                                                                                                                   | `20261125230000_campanita_sede_alertas_fase8.sql`      |
| **Fase 9**      | FAQ, legal y Libro de Reclamaciones             | Completada                                               | Ajuste visual del botón de Google, FAQ con `MatExpansionPanel` y JSON-LD `FAQPage`, propuesta de política por lluvia + aviso preventivo en `venue-weather`, borradores legales Ley N.° 29733, `/libro-reclamaciones` (15 días hábiles) y sello previo al pago.                                                                                        | `20261126000000_libro_reclamaciones_fase9.sql`         |
| **Fase 10**     | Prueba social, deportes y mapa interactivo      | Completada                                               | `GET /api/catalog/public-stats` por etapa (`early`/`growth`) sin datos inventados, elegibilidad de reseñas solo tras jugar, tarjetas de deportes disponibles y mapa gratuito Leaflet + OpenStreetMap (`@defer` en Home + vista Mapa en `/sedes`).                                                                                                     | —                                                      |
| **Fase 11**     | Pulido (pagos, PWA, footer, torneos, SEO)       | Completada                                               | `PaymentTrustBar` (`Pago protegido` + Yape/Plin/Visa/Mastercard), PWA (`manifest.webmanifest`, íconos, `sw.js`, banner), footer de 5 columnas sin datos falsos, botón flotante WhatsApp configurable, `/torneos`, CTA dueños y SEO (`SeoService`, `/canchas/:deporte/:distrito`, JSON-LD).                                                            | `20261127140000_torneos_interes_fase11.sql`            |
| **Fase 12**     | Rendimiento (PageSpeed / Lighthouse)            | Completada _(Desktop ≥ 90 cumplido; Mobile en 76 local)_ | Fuentes autoalojadas con subset de 250 iconos (`-96.5%`), hero AVIF/WebP responsivo + `NgOptimizedImage` + boot-shell en `index.html`, lazy-loading de Supabase JS / `ubigeo-data` / `SearchOverlay` / `VenueAlertDialog` / `leaflet.css`, `provideAnimationsAsync()`, desacoplamiento de Sentry y optimización de `DatabaseService` + `vercel.json`. | —                                                      |

---

## 2. Detalle Técnico de lo Realizado por Fase

### Fase 0 — Auditoría de Angular Material y Medición Base

- **Auditoría completa:** Se revisaron los `63` componentes activos de `apps/web/src/app` identificando controles nativos prioritarios, 30 componentes con imports Material sin uso y el conflicto visual de `azure-blue.css`.
- **Tema Material M3 verde/naranja:** Se creó `apps/web/src/styles/material-theme.scss` (`mat.$green-palette`, `mat.$orange-palette`, tipografía `Plus Jakarta Sans`) con soporte claro y oscuro (`.dark-theme`), retirando `@angular/material/prebuilt-themes/azure-blue.css`.
- **Unificación y migración:** Se migró `ToastService` sobre `MatSnackBar` retirando toasts manuales en 5 vistas, se migraron controles clave en `registro`, `login`, `recuperar`, `sedes`, `navbar`, `footer`, `admin-personal`, `access-check`, `admin-finanzas` y utilidades compartidas, y se limpiaron imports sin uso.
- **Línea base Lighthouse (`https://canchero-iota.vercel.app/`):**
  - **Escritorio:** Performance `87`, Accessibility `95`, Best Practices `96`, SEO `100`, FCP `0.9 s`, LCP `1.5 s`, TBT `10 ms`, CLS `0.002`, Speed Index `2.8 s`, peso `3,327 KiB`.
  - **Móvil:** Performance `66`, Accessibility `95`, Best Practices `96`, SEO `100`, FCP `3.0 s`, LCP `6.3 s`, TBT `180 ms`, CLS `0.002`, Speed Index `5.2 s`, TTI `8.4 s`, main-thread `2.8 s`, peso `3,327 KiB`.

### Fase 1 — Botón de Login con Google _(y refinamientos posteriores)_

- Se aisló el botón `.btn-google-signin` del tema Material con altura fija para evitar CLS y pruebas dedicadas en `login.spec.ts`.
- En respuesta a revisiones posteriores del usuario:
  - Se eliminó el botón _"Continuar como invitado"_ del Login (limpiando HTML, CSS global/local y agregando regresión en `login.spec.ts`).
  - Se restauró el icono SVG transparente original (`images/google-icon-logo.svg`, `18×18`) y la tipografía heredada del sitio (`font: inherit`) con superficie consistente en modo claro y oscuro (`var(--login-surface)`).

### Fase 2 — Servicio de Archivos Seguro (Base Reutilizable)

- **Base de datos y Storage (`20261125120000_servicio_archivos_seguro.sql`):** Tablas `archivo_seguro`, `archivo_auditoria_acceso` y `archivo_intento_rechazado` con RLS y `REVOKE ALL` para `PUBLIC, anon, authenticated`. Creación de dos buckets privados separados: `canchero-private-media` (chats/publicaciones) y `canchero-kyc-sensitive` (documentos KYC).
- **Pipeline de seguridad en servidor (`apps/api/.../service/files/`):**
  - Lista blanca estricta verificada por contenido real (`MagicBytesDetector`): **JPG, PNG, WebP (≤ 5 MB)** y **PDF, DOCX sin macros (≤ 10 MB)**. Bloquea ejecutables, scripts, comprimidos, SVG, HTML y XML.
  - Escaneo antivirus **antes** de decodificar (`ClamAvAntivirusScanner` por `zINSTREAM` con modo fail-closed en producción + `LocalEicarDevScanner` para desarrollo).
  - `ImageSanitizer`: extrae coordenadas GPS EXIF únicamente cuando el contexto es `OWNER_VERIFICATION`, reescala a ≤ 2048 px y recodifica píxeles puros eliminando metadatos y colas ocultas.
  - `PdfSecurityScanner` (PDFBox 3.0.8) bloquea PDFs cifrados, > 200 páginas, JS, `/OpenAction`, `/Launch`, `/XFA` y adjuntos embebidos.
  - `DocxSecurityScanner` bloquea ZIP genéricos, zip-bombs, zip-slip, XXE, macros VBA/ActiveX y relaciones externas peligrosas.
  - `SensitiveEnvelopeCrypto` cifra documentos KYC con `AES-256-GCM`; `FileRateLimiter` aplica cuotas por usuario e IP; `FileRetentionScheduler` purga registros vencidos cada hora; `SecureFileController` (`/api/files/**`) responde con cabeceras de aislamiento (`nosniff`, `CSP sandbox`, `no-store`).
- **Frontend reutilizable:** `SecureFileService` y `<app-secure-file-uploader>` en Angular Material con progreso, vista previa, cancelación (`/abort`) y limpieza de object URLs.
- **Verificación:** 24/24 pruebas Maven/PostgreSQL 17 real; `secure-file.service.spec.ts` y `secure-file-uploader.spec.ts` en verde.

### Fase 3 — Registro y Verificación de Dueños (Anti-Fraude)

- **Base de datos (`20261125160000_verificacion_duenos_antifraude.sql`):** Columnas de verificación y retención en `sede` (`BORRADOR → EN_REVISION → VERIFICADA → SUSPENDIDA`) y tablas `verificacion_dueno_solicitud`, `verificacion_codigo_contacto` (OTP con hash SHA-256), `verificacion_dueno_historial`, `retencion_pago_dueno` y `reporte_problema_reserva`.
- **5 capas implementadas en backend (`OwnerVerificationService`, `VerificationModels`, `PayoutProtectionService`):**
  1. Identidad: DNI (8 dígitos), selfie sosteniendo DNI, RUC (módulo 11), OTP correo/teléfono y cliente enchufable `HttpIdentityRegistryClient` (`none` / `apisperu` / `decolecta` / `migo`).
  2. Propiedad/autorización: licencia municipal, partida SUNARP, contrato de alquiler o poder notarial; rechaza recibos de luz/agua como prueba única.
  3. Existencia física: código único `CAN-XXXX`, foto con código, contraste GPS EXIF vs. ubicación declarada (≤ 250 m), Google Maps, agenda de videollamada (3–5 min) y visita presencial.
  4. Coincidencia financiera: titular de cuenta bancaria o Yape debe coincidir con la persona o razón social verificada.
  5. Integridad y continuidad: regla _"Una dirección, un dueño"_ (suspensión automática ante dirección duplicada en disputa), declaración jurada (`BORRADOR-LEGAL-V1`) y re-verificación anual (365 días).
- **Protección de pagos y UI:** Retención automática de **7 días** (tope 5 reservas/día) para sedes nuevas y **24 h post-partido** en régimen estándar; diálogo **"Reportar problema"** en `Itinerario` que congela la liquidación (`RETENIDO → EN_DISPUTA`); wizard `/registrar-sede` (`MatStepper`), panel SuperAdmin `/admin/verificaciones` con visor seguro de documentos firmados, e insignia **"Cancha verificada"** condicionada a `venue.verificada === true`.
- **Verificación:** 42/42 pruebas Maven/PostgreSQL 17 real; `owner-verification.spec.ts` y `admin-verificaciones.spec.ts` aprobados.

### Fase 4 — Sedes Destacadas (Home) y Buscador Rápido en el Hero

- **Backend (`VenueService`, `VenueController`, `VenueResponse`):**
  - Cálculo real de promedio y conteo de reseñas excluyendo `es_sintetica = true` (`null` / `0` si no existen reseñas).
  - Cálculo en bloque de `horariosLibresHoy` y `disponibleHoy` en zona `America/Lima` sin consultas N+1.
  - Extensión de `GET /api/venues` con filtros `fecha` y `hora` validados en servidor (`400` en formato inválido) y nuevo endpoint `GET /api/venues/featured` restringido a sedes verificadas con canchas activas.
- **Frontend (`home`, `sedes`, `database.service.ts`):**
  - Buscador rápido en el Hero (Distrito, Deporte, Fecha con `MatDatepicker`, Hora) que navega y sincroniza por URL con `/sedes`.
  - Sección **"Sedes destacadas"** ordenada por calificación real y disponibilidad hoy (`sortFeaturedVenues`), con skeleton de carga y estado vacío honesto sin valores ficticios.
- **Verificación:** 6/6 pruebas backend (incluyendo `VenueFeaturedAndFilterPostgresTest` en PostgreSQL 17 real); `home.spec.ts` y `sedes.spec.ts` en verde.

### Fase 5 — Cómo Funciona y Beneficios

- **Sección "Cómo funciona" (`home.html`/`.ts`/`.css`):** 3 pasos numerados en `<ol>` (`Busca`, `Reserva`, `Paga y juega`) con conectores visuales responsivos y CTA `"Empieza ahora"` hacia `/sedes`.
- **Sección "Beneficios":** 6 tarjetas Material veraces (canchas verificadas, pago seguro liberado tras el partido, confirmación inmediata con QR, precios transparentes, cancelación/reprogramación gratis hasta 24 h antes y soporte hacia `/ayuda` sin teléfonos ficticios).
- **Verificación:** `home.spec.ts` (6/6), `lint:web` y `build:web` en verde.

### Fase 6 — Chats (Adjuntos, Eliminación Anti-Carrera e Info del Mensaje)

- **Base de datos (`20261125200000_chat_adjuntos_eliminacion_estados.sql`):** Soporte para mensajes solo con adjuntos, timestamps `entregado_en`/`visto_en`, borrado para todos y tablas `chat_mensaje_adjunto`, `chat_mensaje_oculto` y `chat_preferencia_usuario`.
- **Backend (`ChatService`, `ChatController`):** Validación de hasta 5 adjuntos limpios de Fase 2; `DELETE .../messages/{id}?scope=everyone|me` con bloqueo transaccional `lockPair` + `SELECT ... FOR UPDATE` devolviendo `409 Conflict` si el mensaje ya fue visto y eliminando archivos físicos del storage al borrar para todos; endpoints `GET .../info` y `GET`/`PUT /api/chat/preferences` con confirmaciones de lectura recíprocas.
- **Frontend (`mensajes`, `delete-message-dialog`, `message-info-sheet`):** Adjuntos con progreso y etiqueta `"Verificando archivo…"`, menú por mensaje (`Info del mensaje`, `Eliminar para todos`, `Eliminar para mí`), `MatDialog` en escritorio / `MatBottomSheet` en móvil, lectura condicionada a `IntersectionObserver` + pestaña visible y `MatSlideToggle` de confirmaciones de lectura.
- **Verificación:** 18/18 pruebas backend (`ChatPhase6PostgresTest`, `ChatPostgresTest`, `SecureFilePostgresTest`, `ChatControllerTest`); `mensajes.spec.ts` 12/12.

### Ajustes Transversales Solicitados (Tarifa Nocturna y Exportación CSV)

- **Hora de inicio de tarifa nocturna (`/admin/canchas`):** Se reemplazó `<input type="time">` por `<mat-select>` (`09:00`–`22:00`), se eliminó el corte fijo `17:00`/`18:00` en `VenueService.java` (`courtsSql`) derivando los tramos desde `min`/`max(hora_inicio)` y se normalizó `hora_inicio_noche` en `database.service.ts` (`CourtTariffsTest` 8/8, `admin-canchas.spec.ts` 20/20).
- **Exportación CSV estructurada (`/admin/finanzas` y `/admin/reservas`):** Nueva utilidad compartida `csv-export.util.ts` con UTF-8 BOM, saltos CRLF, montos numéricos limpios a 2 decimales, mitigación anti-fórmulas OWASP (`=`, `+`, `-`, `@`, `\t`, `\r`), selector de dialecto estándar (`,`) o regional (`;`) vía `MatMenu`, encabezados institucionales, bloques de resumen/desglose y fila `TOTALES` alineada.

### Fase 7 — Archivos en Publicaciones

- **Base de datos (`20261125220000_publicaciones_adjuntos_fase7.sql`):** Publicaciones con solo adjuntos, `actualizado_en` y tabla `publicacion_perfil_adjunto` (hasta 5 adjuntos con `orden 0..4` y `texto_alternativo` ≤ 200 caracteres).
- **Backend (`CommunityProfileService`, `SecureFileService`, `ImageSanitizer`):** Límite elevado a 5 archivos por publicación, variantes responsive firmadas con HMAC (`480w`, `960w`, `1600w`), acceso público restringido estrictamente a adjuntos activos de `COMMUNITY_POST`, y `PUT`/`DELETE /api/community/posts/{id}` con borrado en cascada del storage autorizado solo al autor (`403` para terceros).
- **Frontend (`community-profile`):** Adjuntos con conversión automática de JPG/PNG a WebP en cliente cuando reduce tamaño, `<picture>` con `srcset` firmado y `loading="lazy"`, texto alternativo, edición y eliminación visibles solo para el autor.
- **Verificación:** 20/20 pruebas backend en PostgreSQL 17 real; 52/52 pruebas frontend.

### Fase 8 — Campanita por Sede y Alertas

- **Base de datos (`20261125230000_campanita_sede_alertas_fase8.sql`):** Tablas `sede_suscripciones`, `alerta_disponibilidad` y `notificacion_usuario` con RLS y `REVOKE ALL`.
- **Backend (`VenueAlertService`, `VenueAlertController`, `/api/me/alerts/**`):**
  - 5 tipos activables/desactivables individualmente: `disponibilidad`, `promociones`, `novedades`, `recordatorio_reserva` y `cambios_sede`.
  - Solo canal **En la app** habilitado (WhatsApp y Correo rechazados con `400` en servidor mientras no estén conectados).
  - Anti-spam: agrupación en ventana de `60 minutos` y tope diario de `8` notificaciones/usuario (`America/Lima`).
  - Conectado a eventos reales en `BookingService` (cancelación/reprogramación), `VenueService` (nueva cancha, rebaja de tarifa, desactivación), `VenueHoursService` (cambio de horario) y tarea `@Scheduled` para recordatorios 2 h antes del partido.
- **Frontend:** `VenueAlertsService` con actualización optimista y rollback, `<app-venue-alert-bell>`, `<app-venue-alert-dialog>`, campana en `Navbar` con badge de no leídas y panel `/notificaciones` protegido por `authGuard`.
- **Verificación:** 44/44 pruebas backend en PostgreSQL 17 real; 48/48 pruebas frontend.

### Fase 9 — FAQ, Legal y Libro de Reclamaciones

- **FAQ con SEO (`ayuda` + `help-data.ts`):** Acordeón `MatExpansionPanel` con buscador, filtro por categorías, JSON-LD `FAQPage` dinámico y las 7 preguntas clave incluyendo la **propuesta de política ante lluvia** (reprogramación sin penalidad si impide jugar o vuelve insegura la cancha, ajuste de diferencia o devolución, aviso preventivo basado en ubicación y horario de la cancha en `venue-weather.ts`). Retirado el teléfono ficticio `+51 987 654 321`.
- **Libro de Reclamaciones virtual (`20261126000000_libro_reclamaciones_fase9.sql`, `ClaimsBookService`, `ClaimsBookController`, `/libro-reclamaciones`):** Correlativo único, validaciones de documento/menor de edad/tutor en servidor, cálculo automático de **15 días hábiles** (Ley N.° 31435), rate limit por IP y consulta autenticada `/api/claims/my`.
- **Borradores legales y confianza en checkout:** Borradores de Términos y Política de Privacidad bajo **Ley N.° 29733** marcados para revisión de abogado, enlaces en `Footer` y sello de seguridad + resumen de políticas antes de pagar en `checkout.html`.
- **Verificación:** 12/12 pruebas backend en PostgreSQL 17 real; 50/50 pruebas frontend.

### Fase 10 — Prueba Social, Tipos de Deporte y Mapa Interactivo

- **Prueba social real y reseñas verificadas (`CatalogController`, `VenueService`, `BookingService`, `ReviewController`):**
  - `GET /api/catalog/public-stats` devuelve métricas reales desde PostgreSQL con etapa `early` o `growth` y `testimonials: []` (sin testimonios inventados).
  - `GET /api/reviews/sede/{sedeId}/eligibility` y validación en `createReview` aseguran que solo quien completó una reserva cuyo horario ya terminó puede reseñar; se excluyen reseñas sintéticas y se muestra la insignia `"Jugó en esta sede"`.
- **Tipos de deporte y mapa gratuito:** Tarjetas de deportes en Home generadas solo desde canchas activas reales; nuevo componente `VenuesExplorerMap` con carga diferida de Leaflet + tiles gratuitos de OpenStreetMap (`@defer (on viewport)` en Home y selector **Lista | Cuadrícula | Mapa** con filtro de zonas de Lima/Callao/otras ciudades en `/sedes`); reemplazo de tiles no oficiales en `VenueMap`.
- **Verificación:** 24/24 pruebas backend; 47/47 pruebas frontend (`leaflet-src` en chunk lazy de `149.42 kB`).

### Fase 11 — Pulido (Pagos, PWA, Footer, Torneos, CTA y SEO)

- **Pagos:** Componente `PaymentTrustBar` con candado `"Pago protegido"` y badges SVG de **Yape, Plin, Visa y Mastercard** en `checkout.html` y `card-payment.html`. _(Adicionalmente el repositorio incluye el módulo de pago con tarjeta embebido de Mercado Pago documentado en `docs/MERCADOPAGO_TARJETAS.md` con migración `20261126055504_mercadopago_card_brick.sql`)._
- **PWA instalable:** `manifest.webmanifest`, íconos PNG (`192`, `512`, `maskable`, `apple-touch-icon`), `sw.js` (sin cachear `/api/*`), `PwaInstallService` y `PwaInstallBanner`, más cabeceras en `vercel.json`.
- **Footer y contacto real:** Retiro de dirección y teléfono ficticios en `environment.ts`, sanitización en `load-env.mjs`, footer de **5 columnas** (Marca, Sedes por zona, Servicios, Información legal, Contacto) y `FloatingWhatsapp` activable solo si existe `PUBLIC_CONTACT_WHATSAPP`.
- **Torneos y CTA complejos:** Migración `20261127140000_torneos_interes_fase11.sql`, `POST /api/tournaments/interest` idempotente con rate limit por IP, página `/torneos` `"Próximamente"` y bloque CTA `"¿Tienes una cancha? Únete y recibe más reservas"` en Home.
- **SEO técnico:** `SeoService` conectado a `NavigationEnd` (títulos, descripciones, canonical y Open Graph por ruta), rutas `/canchas/:deporte` y `/canchas/:deporte/:distrito`, JSON-LD `SportsActivityLocation` en `/sedes/:id` y `sitemap.xml` actualizado.
- **Verificación:** 11/11 pruebas backend, 8/8 `test:env`, 99/99 pruebas frontend y `build:web` en verde.

### Fase 12 — Rendimiento (PageSpeed / Lighthouse)

- **Fuentes autoalojadas (`scripts/sync-fonts.mjs` + `src/styles/fonts.css`):** Retiro de Google Fonts CSS y `Roboto`; `Material Symbols Outlined` bajó de **2,322 KB a 80.7 KB (-96.5%)** con subset de 250 iconos + `Plus Jakarta Sans` (26.7 KB) + `Outfit` (31.5 KB) con `font-display: swap`.
- **Hero LCP y optimización de imágenes:** Variantes AVIF y WebP (`640w`, `1024w`, `1600w`, recorte panorámico `1600×585`, bajando de `265 KB` a `17.1 KB` AVIF en móvil / `41.5 KB` escritorio), `NgOptimizedImage` con `priority` + `IMAGE_LOADER` en Home, boot-shell estático inicial en `index.html` (oculto en subrutas) y optimización `fm=webp&q=70` para fotos de Unsplash bajo el pliegue.
- **Code-splitting y red:** `provideAnimationsAsync()`, desacoplamiento de `initializeMonitoring()` (Sentry en idle tras `bootstrapApplication`), importación dinámica de `@supabase/supabase-js` (`222.34 kB` fuera del bundle inicial) y `ubigeo-data`, `@defer (when searchOverlayOpen())` en `Navbar`, importación dinámica de `VenueAlertDialog`, extracción de `leaflet.css` a carga bajo demanda (`ensureLeafletStyles()`), eliminación de llamadas redundantes (`/api/courts` duplicado y `/api/bookings` sin sesión) + `ensureOperationalData()` diferido en `DatabaseService`, y `Cache-Control` inmutable para `/fonts/(.*)` y `/styles/(.*)` en `vercel.json`.
- **Resultados medidos (Fase 0 Vercel vs. Fase 12 `dist` local comprimido):**
  - **Bundle inicial:** `1.34 MB` raw / `302.98 kB` transfer → **`928.64 kB` raw (-30.9%) / `215.08 kB` transfer (-29.0%)**.
  - **Peso total de página:** `3,327 KiB` → **`840 KiB` Desktop / `796 KiB` Mobile** (**`643 KiB` / `601 KiB`** excluyendo el script inyectado por el proxy antivirus local, **-81% a -82%**).
  - **Desktop:** Performance **`87 → 92`** (**`98`** sin proxy AV), FCP `0.9 s → 0.6 s` (`0.4 s`), LCP `1.5 s → 1.4 s` (`1.1 s`), TBT `10 ms → 10 ms` (`0 ms`), CLS `0.002 → 0.001`.
  - **Mobile:** Performance **`66 → 76`** (+10 pts), FCP `3.0 s → 2.3 s` (`1.4 s` sin proxy AV), TBT `180 ms → 90 ms` (-50%), Speed Index `5.2 s → 3.0 s` (`2.3 s`), Main-thread `2.8 s → 1.3 s` (-54%), CLS `0.003`.
- **Verificación:** `lint:web` en verde, 7/7 suites críticas (107/107 pruebas) aprobadas y `build:web` exitoso.

---

## 3. Cosas que Quedaron Pendientes

### A. Despliegue, Base de Datos y Configuración en Producción (Crítico)

1. **Commit, push y redespliegue:** Publicar los cambios de `canchas-platform/` en Git, desplegar el frontend en **Vercel** y el backend en **Render**, y correr PageSpeed Insights en vivo sobre `https://canchero-iota.vercel.app/` (con HTTPS real y CDN global).
2. **Aplicar migraciones SQL en Supabase (en orden):**
   - `20261125120000_servicio_archivos_seguro.sql` (Fase 2)
   - `20261125160000_verificacion_duenos_antifraude.sql` (Fase 3)
   - `20261125200000_chat_adjuntos_eliminacion_estados.sql` (Fase 6)
   - `20261125220000_publicaciones_adjuntos_fase7.sql` (Fase 7)
   - `20261125230000_campanita_sede_alertas_fase8.sql` (Fase 8)
   - `20261126000000_libro_reclamaciones_fase9.sql` (Fase 9)
   - `20261126055504_mercadopago_card_brick.sql` _(solo si se activa pago embebido con tarjeta de Mercado Pago; revisar `docs/MERCADOPAGO_TARJETAS.md`)_
   - `20261127140000_torneos_interes_fase11.sql` (Fase 11)
3. **Variables de entorno en Backend (Render) — nunca en frontend:**
   - **Fase 2 (Archivos y AV):** `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `CLAMAV_HOST`, `CLAMAV_PORT=3310`, `FILES_AV_MODE=clamav`, `FILES_SIGNING_SECRET` (≥ 32 bytes), `FILES_SENSITIVE_ENCRYPTION_KEY` (Base64 AES-256 de 32 bytes), `FILES_SENSITIVE_RETENTION_DAYS=180`.
   - **Fase 3 (Verificación):** `IDENTITY_API_PROVIDER` (`none` por defecto o `apisperu` / `decolecta` / `migo`), `IDENTITY_API_TOKEN`, `OWNER_OTP_DEV_ECHO=false`, parámetros de retención/topes (`OWNER_*`).
   - **Fase 8 (Alertas):** `ALERTS_DAILY_LIMIT_PER_USER=8`, `ALERTS_GROUPING_WINDOW_MINUTES=60`, `ALERTS_MAX_AVAILABILITY_WATCHES=15`, `ALERTS_EMAIL_ENABLED=false`, `ALERTS_WHATSAPP_ENABLED=false`.
   - **Pagos (Mercado Pago):** `MERCADOPAGO_ENABLED`, `MERCADOPAGO_ACCESS_TOKEN`, `MERCADOPAGO_PUBLIC_KEY`, `MERCADOPAGO_COLLECTOR_ID`, `MERCADOPAGO_WEBHOOK_SECRET`, `MERCADOPAGO_PASS_SECRET`, `MERCADOPAGO_PUBLIC_URL`, `MERCADOPAGO_WEBHOOK_URL`.
4. **Variables públicas de contacto/redes en Vercel (Fase 11):**
   - Configurar `PUBLIC_CONTACT_WHATSAPP` (activa automáticamente el botón flotante), `PUBLIC_CONTACT_EMAIL`, `PUBLIC_CONTACT_ADDRESS`, `PUBLIC_SOCIAL_INSTAGRAM`, `PUBLIC_SOCIAL_FACEBOOK` y `PUBLIC_SOCIAL_TIKTOK`.

### B. Revisiones Legales y Decisiones de Negocio (Obligatorio antes de lanzar al público)

1. **Validación por abogado en Perú:**
   - Textos definitivos de **Términos y Condiciones** y **Política de Privacidad** conforme a la **Ley N.° 29733** (consentimiento, finalidad, derechos ARCO y plazo de retención/purga de DNI, selfie y contratos en `canchero-kyc-sensitive`).
   - **Declaración jurada de dueños** (`BORRADOR-LEGAL-V1`), cláusulas de **retención de pagos** (24 h estándar / 7 días sedes nuevas), topes y **reembolsos ante disputas**.
   - **Libro de Reclamaciones virtual:** completar **Razón Social**, **RUC** y **domicilio fiscal** reales de la empresa en el formulario y constancia conforme a normativa de INDECOPI / Ley N.° 31435.
2. **Aprobación oficial de la política de lluvia:** Confirmar y aprobar la propuesta redactada en FAQ/Términos/Checkout (reprogramación sin penalidad si la lluvia vuelve insegura la cancha, ajuste de diferencia o devolución, y rol preventivo del pronóstico).

### C. Integraciones y Funcionalidades Post-MVP Diferidas

1. **Validación automática RENIEC (DNI) / SUNAT (RUC):** Elegir entre sincronizar diariamente el **Padrón Reducido Oficial de SUNAT** (costo S/ 0, sin límites) y/o activar un proveedor externo (`APISPERU`, `Decolecta`, `MIGO.PE` o `AQPFACT`).
2. **Envío real de OTP por SMS/WhatsApp (Fase 3)** y activación de canales **Correo / WhatsApp** en alertas (Fase 8), actualmente deshabilitados de forma intencional hasta contratar proveedor oficial.
3. **Motor antifraude automático avanzado (Fase 3):** Detección automática de precios anómalos, cuentas bancarias/dispositivos compartidos entre múltiples sedes y picos inusuales de reservas.
4. **Testimonios reales (Fase 10):** Recopilar testimonios reales con autorización explícita de jugadores/complejos cuando haya masa crítica para poblar el bloque en Home.

---

## 4. Posibles Correcciones y Mejoras Técnicas Priorizadas

| Prioridad | Área                                                             | Hallazgo actual                                                                                                                                                                                                                                                    | Corrección recomendada                                                                                                                                                                                                                                                                                                                                 |
| :-------- | :--------------------------------------------------------------- | :----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | :----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Alta**  | **Tests unitarios (`itinerario.spec.ts`)**                       | Persisten **3 fallos preexistentes** (Casos 2, 4 y 5) porque el fixture usa la fecha fija `'2026-11-20'`, ya pasada respecto a la fecha actual.                                                                                                                    | Reemplazar las fechas fijas por fechas relativas al reloj actual o congelar el tiempo con `vi.useFakeTimers()` para que toda la suite `npm run test:web` pase al 100%.                                                                                                                                                                                 |
| **Alta**  | **Rendimiento Mobile (`76` vs meta `≥ 80`) y LCP (`5.4–5.8 s`)** | En CSR, Angular reemplaza el DOM del boot-shell al hidratar `<app-root>`; además el bundle inicial (`928.64 kB`) excede en `128.64 kB` el warning budget de `800 kB`, y el _cold start_ del backend en Render puede disparar el fallback a Supabase JS (`57 KiB`). | 1) Evaluar **Prerendering estático / `@angular/ssr` parcial** con `withIncrementalHydration()` solo en rutas públicas SEO (`/`, `/sedes`, `/sedes/:id`, `/ayuda`, `/torneos`). 2) Reducir módulos Material compartidos en el shell inicial para bajar de `800 kB`. 3) Evitar _cold starts_ en Render (instancia activa o caché edge en `/api/venues`). |
| **Alta**  | **Seguridad de subidas legadas (Fase 2)**                        | `database.service.ts` conserva `uploadPublicImage` directo a Storage y `player-profile.ts` aún menciona `image/svg+xml`.                                                                                                                                           | Migrar `uploadPublicImage` y avatares a `SecureFileService` y retirar completamente `image/svg+xml` para garantizar escaneo antivirus y sanitización en el 100% de subidas.                                                                                                                                                                            |
| **Media** | **Rate limiting en memoria (Backend)**                           | `FileRateLimiter`, `LoginIpLimiter`, `ClaimsBookService` y `TournamentInterestService` guardan contadores en memoria local de la JVM.                                                                                                                              | Si la API escala a más de una réplica en Render/cloud, migrar el almacenamiento de cuotas a Redis o a una tabla ligera en PostgreSQL.                                                                                                                                                                                                                  |
| **Media** | **WebP server-side (Fase 7) y warning `jsqr`**                   | En Fase 7 el navegador convierte a WebP, pero la JVM re-codifica variantes `srcset` en PNG/JPEG por falta de encoder WebP nativo JNI; además `ng build` advierte que `jsqr` en `access-check.ts` es CommonJS.                                                      | Evaluar codificador WebP nativo/CDN de imágenes para variantes server-side y agregar `jsqr` a `allowedCommonJsDependencies` (o sustituirlo por una alternativa ESM/`BarcodeDetector`).                                                                                                                                                                 |
| **Baja**  | **Cobertura restante de Angular Material (Fase 0)**              | En módulos internos secundarios de administración (`admin-caja`, `admin-catalogo`, `admin-pos`, `admin-compras`, `admin-inventario`) aún conviven algunas tablas/modales HTML nativos.                                                                             | Completar de forma incremental la migración a `MatTable`, `MatDialog` y `MatTabGroup` durante el mantenimiento de cada pantalla admin.                                                                                                                                                                                                                 |
| **Baja**  | **Finales de línea Git (`LF` vs `CRLF`)**                        | `git diff` reporta advertencias repetidas `LF will be replaced by CRLF` en Windows.                                                                                                                                                                                | Añadir un archivo `.gitattributes` con `* text=auto eol=lf` para unificar finales de línea entre Windows y entornos CI/Linux.                                                                                                                                                                                                                          |

---

## 5. Resumen de Verificaciones Ejecutadas

- **Backend (`apps/api`, Maven + PostgreSQL 17 real):** Todas las suites de integración y unitarias nuevas y de regresión ejecutadas por fase finalizaron con `BUILD SUCCESS` (`FileSecurityInspectorsTest`, `SecureFileControllerTest`, `SecureFilePostgresTest`, `OwnerVerificationPostgresTest`, `OwnerVerificationControllerTest`, `VenueFeaturedAndFilterPostgresTest`, `CourtTariffsTest`, `ChatPhase6PostgresTest`, `CommunityPostsPhase7PostgresTest`, `VenueAlertsPhase8PostgresTest`, `ClaimsBookPhase9PostgresTest`, `PublicSocialProofPhase10PostgresTest`, `TournamentInterestPhase11PostgresTest`, `ApiAuthorizationInterceptorTest`).
- **Frontend (`apps/web`):**
  - `npm run lint:web` (`tsc -p tsconfig.app.json --noEmit && tsc -p tsconfig.spec.json --noEmit`): **aprobado (`exit code 0`)**.
  - `npm run test:env` (`load-env.test.mjs`): **8/8 aprobadas**.
  - `ng test` (Vitest): todas las suites nuevas y modificadas en las Fases 0–12 pasaron al 100% (última corrida Fase 12: **7/7 archivos, 107/107 pruebas**; único fallo preexistente detectado en la suite completa: 3 casos de fecha fija en `itinerario.spec.ts`).
  - `npm run build:web`: **compilación de producción exitosa (`exit code 0`)** con `928.64 kB` iniciales (`215.08 kB` transfer estimado).
