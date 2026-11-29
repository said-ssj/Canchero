# Revisión local del frontend y alta de dueños

Fecha: 28 de noviembre de 2026. Alcance: cambios locales, sin commit, push ni despliegue.

## Problema confirmado

El registro público de la API aceptaba solicitudes con rol de dueño y asignaba ese rol inmediatamente. La promesa del formulario de esperar una aprobación no estaba respaldada por este flujo. También se revisó el uso de roles ya almacenados y sesiones existentes.

## Comportamiento corregido

- El registro público crea jugadores, incluso si se solicita ser dueño. Solicitar roles administrativos sigue rechazándose.
- El usuario completa su perfil obligatorio y después accede a `/registrar-sede` para presentar la solicitud de verificación. El registro nunca abre directamente el panel.
- El rol efectivo de dueño requiere una solicitud VERIFICADA, sede asociada, revisor y fecha, las cinco capas aprobadas, videollamada completada, titular coincidente, declaración aceptada y reverificación vigente.
- Esa aprobación se consulta en el servidor al resolver la identidad. Una sesión anterior no conserva acceso si se suspende la aprobación.
- Los permisos por sede rechazan al dueño sin aprobación incluso si su rol sigue almacenado en la base de datos. No se modifican masivamente las cuentas existentes ni se aprueban sedes automáticamente.
- El cambio manual de rol a dueño también exige la aprobación. El flujo de verificación existente conserva sus comprobaciones de identidad, local, cancha, cobro y declaración.
- El login ofrece un botón independiente «Crear cuenta de jugador» que abre `/registro?rol=jugador`.
- Se aclara en el registro que crear una cuenta personal no habilita el panel de dueño. Se abrevia el selector a «Soy Dueño» para que no se recorte en móvil.

## Revisión visual

Se comprobaron el login y la navegación al registro en Brave local. El botón nuevo se ve en escritorio y móvil, con icono Material y radio de 4 px. En móvil de 390 px el login tiene ancho de contenido y desplazamiento horizontal de 390 px; el registro también cabe sin desbordamiento. Se restauró el tema claro y se retiró la simulación de viewport.

En la revisión previa del mismo trabajo se corrigieron iconos ausentes del subconjunto de Material Symbols, texto del perfil que se superponía, truncamiento de los filtros del hero y desbordamiento del encabezado en pantallas pequeñas.

## Supabase: migración preparada, sin aplicar

`20261128161846_alta_publica_sin_roles_elevados.sql` elimina el ID numérico de rol de respaldo del trigger de altas, selecciona únicamente roles públicos activos y falla de forma segura si no existen. Evita vincular automáticamente una cuenta de Google nueva a una cuenta Canchero previa solo por coincidir el correo: ese vínculo debe confirmar la cuenta mediante la API. Fija el search_path y mantiene denegada la ejecución directa a los roles del navegador.

Los cuatro escenarios se probaron en PostgreSQL local desechable: metadata con rol privilegiado, ausencia de rol de jugador, correo existente y usuario Google nuevo. No se registraron cuentas reales ni se modificó el trigger remoto. Esta migración deberá incluirse en la publicación coordinada; los cambios locales de API tampoco protegen todavía el despliegue publicado.

## Comprobaciones

- Pruebas específicas de AuthService, UserService, permisos por sede y trigger de alta: aprobadas.
- Frontend: 470 pruebas existentes y dos pruebas nuevas de redirección posterior al registro aprobadas.
- Build y revisión de tipos: aprobados. Persisten los avisos previos de tamaño inicial (~929 kB frente a 800 kB) y CommonJS de jsQR.
- Backend: suite completa aprobada, 364 pruebas en 69 clases, sin fallos, errores ni omitidas. Evidencia privada: `owner-security-full.log`.

## Límites y publicación pendiente

Las 49 sedes conservan su información, pero todavía no tienen una verificación aprobada. No se inventaron aprobaciones para hacerlas aparecer en el catálogo ni para desbloquear el checkout. Esa parte de la revisión visual requiere una sede aprobada mediante el proceso real.

No se crearon cuentas, enviaron mensajes, subieron documentos personales ni realizaron cobros o devoluciones. No se publicó ningún cambio. La preparación de antivirus y secretos en Render descrita en el informe de auditoría anterior continúa pendiente antes del despliegue.


## Ajustes posteriores de registro, Inicio y catálogo

Se sustituyó la tarjeta aislada del registro por la composición dividida del login, reutilizando su hoja de estilos y ThemeToggle. El formulario conserva sus validaciones, campos, términos y redirección al perfil; la intención de ser dueño sigue pasando por verificación. Se ocultan el encabezado y pie públicos en ambas pantallas de acceso. Se verificaron los dos temas, el selector de tipo de cuenta y anchos de 390 y 320 px sin desbordamiento horizontal. Las etiquetas de confirmación y nombre del complejo se acortaron para evitar recortes.

El buscador de Inicio se limita a 1040 px con menor relleno y controles de 46 px. La invitación a dueños recupera el degradado verde a naranja y su botón secundario tiene fondo blanco en claro. La campana y la estrella de las fotos usan superficies compactas de 28 px y estados activos dorados. El filtro «Todas las Sedes» mantiene texto blanco sobre verde.

Se añadió una preferencia de ubicación aproximada compartida en memoria entre Inicio y Sedes. Solo se solicita al pulsar «Buscar cerca de mí», con enableHighAccuracy=false, tiempo máximo de diez segundos y redondeo a una cuadrícula de 0,1 grados antes de conservarla. No se persiste en Storage ni se guarda en la cuenta; se puede quitar e invalida callbacks pendientes. Se ordena el catálogo por distancia únicamente con el orden «Recomendados», respetando los filtros manuales y los órdenes por precio o valoración. Ambos mapas muestran hasta tres sedes a menos de 100 km y encuadran la zona sin mostrar un pin exacto del visitante. El mapa continúa disponible si se deniega el permiso. La fuente cartográfica sigue siendo OpenStreetMap, con las peticiones normales de teselas de la zona mostrada.

Verificación adicional: suite de frontend de 476 pruebas aprobada; después de añadir una comprobación de integración del mapa se aprobaron las 12 pruebas de ubicación, mapa y redirección de registro. Revisión de tipos y build correctos; permanecen los avisos previos de presupuesto inicial y jsQR CommonJS. El permiso real de ubicación no se concedió durante la inspección: aceptación, rechazo y respuestas tardías se verificaron con la API simulada en pruebas. No se crearon cuentas, activaron suscripciones reales ni publicaron cambios.

Referencia de la API del navegador: https://developer.mozilla.org/en-US/docs/Web/API/Geolocation/getCurrentPosition . Desactivar alta precisión no obliga al navegador a devolver una zona gruesa; por eso se aplica además el redondeo local antes de conservar la posición.


## Documentos legales completos

Se ampliaron los Términos y Condiciones y la Política de Privacidad en páginas independientes con once secciones cada una, índice plegable, referencias oficiales, fecha y enlaces entre documentos. Se retiraron del registro los dos textos cortos del diálogo; ahora los enlaces abren la versión completa en otra pestaña, fuera de la etiqueta del checkbox, preservando los datos introducidos. La aceptación de términos y la información de privacidad no se presentan como autorización para publicidad.

Se documentaron cuenta y menores, verificación de dueños, reservas y pagos, uso compartido de QR, cancelaciones, lluvia, comunidad y reclamos. En privacidad se distinguen perfil público, mensajes sin E2EE, documentos de verificación, ubicación aproximada, proveedores de nube, transferencias potenciales, almacenamiento local, conservación y derechos ARCO. Se corrigió la referencia normativa al D.S. 016-2024-JUS y se aclaró que desvincular la sesión local no borra los datos del servidor ni la exportación actual contiene necesariamente todos los registros.

El usuario confirmó que aún no están definidos el responsable, razón social o nombre, RUC, domicilio y contacto formal. Se conservaron como pendientes explícitos en el borrador, sin inventarlos ni afirmar inscripción de bancos de datos o certificaciones. La política comercial de 24 horas y la regla de lluvia siguen identificadas como propuestas que deben aprobarse antes de ofrecerlas definitivamente. Deben cerrarse la conservación, los destinatarios y regiones efectivos y los canales de atención antes de publicar. El texto no constituye una validación de cumplimiento jurídico.

Se verificó en el navegador que abrir términos conserva un nombre sintético en el formulario; luego se retiró ese texto sin enviar el registro ni aceptar condiciones. El índice permanece en la misma página y desplaza a su sección. Lectura comprobada en tema claro y oscuro, y privacidad en móvil de 390 px sin desbordamiento horizontal. Se restauraron el viewport y tema, y se cerró la pestaña temporal de prueba. Pruebas de registro y Libro de Reclamaciones: tres aprobadas; tipos y compilación correctos. No se publicó ni envió el contenido a terceros.

## Acceso local y catálogo público

Se encontró la API local detenida: ambos accesos necesitan la API, incluido el intercambio de identidad de Google. El comando raíz `dev:api` ahora usa el script existente que carga la configuración privada; la documentación indica arrancar web y API por separado. No se cambió la URL de producción ni la configuración remota de Supabase. Un flujo OAuth de diagnóstico cancelado confirmó el retorno a `http://localhost:4200/auth/google/callback`; no equivale a una autenticación completa de una cuenta Google.

Se corrigió una consulta anidada en `AuthService.currentUser`: la evaluación de aprobación del dueño ocurría dentro del RowMapper y solicitaba otra conexión sin liberar la primera. Ahora se cierra la lectura de identidad antes de consultar la aprobación. La prueba de regresión usa un pool de una sola conexión y peticiones concurrentes, conservando la degradación a jugador cuando falta aprobación. Se retiró del menú la deducción de permisos por palabras en nombre o correo. Las pruebas enfocadas de autenticación aprobaron 26 casos de backend y 25 de frontend. La comprobación HTTP real posterior respondió 200 al login y a nueve peticiones concurrentes de sesión, perfil y reservas.

Los registros también mostraron una interrupción de resolución DNS del pooler de Supabase y conexiones cerradas después de suspensión o salto de reloj del equipo. Al revisar nuevamente, DNS y API respondieron sin cambiar credenciales, TLS ni direcciones de base de datos. No se atribuye esa interrupción a un cambio de contraseña ni a una URL OAuth incorrecta.

La consulta de solo lectura confirmó 49 sedes activas en BORRADOR y ninguna VERIFICADA; `/api/venues` respondió 200 con una lista vacía. No se aprobaron sedes automáticamente ni se eliminaron registros. La pantalla distingue esta situación de un fallo de red y explica que las sedes se publican tras revisión. Se retiró la carga alternativa de tablas directamente desde Supabase para el catálogo público: una caída de API conserva el catálogo anterior y permite reintentar, sin saltarse la verificación. También se filtran las sedes públicas por estado explícito para evitar mezclar borradores administrativos.

Se sustituyó el indicador grande de carga por un estado compacto accesible y tres tarjetas skeleton estáticas con proporciones de lista o cuadrícula, tokens de tema y esquinas de 4 px. Se comprobó visualmente el skeleton en claro y oscuro y el estado final del catálogo. En móvil no hubo desbordamiento horizontal; se restauraron tema y viewport. No se crearon cuentas, enviaron mensajes ni se realizaron pagos o despliegues.

Validación de esta revisión: suite completa de frontend con 482 pruebas aprobadas y 81 archivos; después se añadió el caso de catálogo vacío sin consulta global de canchas, con las 14 pruebas enfocadas del servicio aprobadas. Compilación y tipos correctos; persisten los avisos previos de presupuesto inicial y jsQR CommonJS. La validación inicial de la nueva prueba de filtrado necesitó completar su fixture con canchas activas, porque una sede sin canchas no pertenece al catálogo público; la ejecución corregida pasó los 29 casos de sedes y carga.

## Visibilidad del acceso pendiente de dueño

El usuario confirmó que la cuenta afectada era la cuenta existente de dueño. La lectura de la base mostró rol almacenado `dueno` activo y ninguna solicitud de verificación para esa identidad. La política añadida previamente devolvía `cliente` como permiso efectivo y ocultaba el panel sin explicar por qué. Ese efecto también alcanza cuentas anteriores al proceso de verificación; no se ha resuelto mediante aprobaciones automáticas, cambios de rol ni excepciones por correo.

La respuesta autenticada incluye ahora `verificacionDuenoRequerida`, calculado exclusivamente en el servidor. La interfaz conserva permisos de jugador, identifica al dueño pendiente y ofrece «Verificar acceso de dueño». Entrar a `/admin` en ese estado redirige al trámite en lugar de regresar al inicio sin explicación. La pantalla del trámite explica el requisito y conserva acceso a reservas y pases. La consulta de aprobación se ejecuta una sola vez por identidad, después de liberar la conexión de lectura.

## Catálogo de demostración local

El usuario confirmó que los complejos actuales son inventados para la demostración académica. Se habilitó una vista previa mediante `CANCHERO_LOCAL_CATALOG_PREVIEW=true` únicamente en la configuración privada local. No se cambiaron los estados BORRADOR ni se añadieron aprobaciones, identidades verificadas o roles privilegiados.

La API permite BORRADOR y VERIFICADA en listado y detalle solo cuando se solicita explícitamente la vista previa, el entorno es development/test y el servidor está ligado a 127.0.0.1 o ::1. Rechaza arrancar con esa opción en producción, en Render/Vercel o expuesto a interfaces externas. El script local liga la API a loopback; se declaró explícitamente APP_ENVIRONMENT=development porque antes el frontend lo infería pero el backend no lo tenía definido. Fuera de esta opción se conserva el filtro público original. Las sedes suspendidas o rechazadas siguen excluidas.

El generador de configuración web desactiva la opción en builds de nube, con entorno de producción o API remota. El navegador solo permite borradores si además está en localhost. Se verificó en el navegador el fin de carga, 48 tarjetas y la apertura de una ficha con sus canchas; no se contactó a teléfonos ni se realizó ningún pago. Las fichas no reciben sello de verificación. La vista previa no habilita el panel del dueño pendiente ni modifica la configuración de pagos.

Pruebas aprobadas: consulta SQL con y sin verificación, rechazo de entornos no locales, exclusión de suspendidas y conservación del estado no verificado; 31 pruebas de sedes/carga en frontend y nueve del generador de configuración. Tipos y compilación correctos, con los avisos previos de presupuesto inicial y jsQR. Sin publicación ni despliegue.

## Acceso de presentación al panel de dueño

A petición del usuario se restauró el acceso rápido de su cuenta existente al panel administrativo local. La opción privada `CANCHERO_LOCAL_OWNER_PREVIEW_ID` contiene un único UUID leído de la cuenta identificada por el usuario; no se deduce un permiso por nombre o correo. Requiere el modo de catálogo local, entorno development/test y API ligada a loopback, y se rechaza en producción o nube. La política común evita diferencias entre catálogo y autenticación.

Solo una identidad cuyo rol almacenado ya sea dueño puede utilizar la opción. No promueve jugadores ni crea administradores, no modifica las verificaciones y no otorga superadministración. Si la identidad tiene una solicitud de verificación, se aplica la política habitual, de modo que la presentación no puede sobreponerse a una suspensión o rechazo. La marca de presentación procede del servidor en la identidad autenticada y no de un parámetro del navegador. Las consultas conservan el alcance a sedes propias y los permisos por sede.

Se recargó la sesión existente y se verificó el enlace Administración en la barra superior, su destino /admin y la entrada efectiva a /admin/sedes. El panel mostró las dos sedes propias y el menú de gestión. Se dejó abierto el panel sin editar sedes, crear solicitudes, asignar roles o realizar operaciones de caja. Se añadieron comprobaciones de UUID distinto, rol de jugador, entorno no local, solicitud suspendida y aislamiento frente a sedes ajenas. No se publicó ningún cambio.

## Nombres visibles en lugar de iconos

El texto CLOUD del clima se debía a que `cloud` faltaba en la fuente local de Material Symbols. El generador solo recogía la asignación directa de `icon`; omitía las ramas condicionales como `icon: code === 3 ? 'cloud' : ...`. Se amplió el análisis con el parser TypeScript ya instalado, incluyendo ramas de iconos en objetos, variables e interpolaciones de plantilla, sin tomar como iconos las condiciones o las etiquetas de texto.

Se regeneró únicamente la fuente de iconos desde Google Fonts: 275 nombres, con nueva versión de caché en fonts.css y sin modificar las fuentes de texto. Se añadieron dos pruebas del generador para todas las condiciones meteorológicas y expresiones condicionales. Comandos: `npm run test:icons` y `npm run fonts:sync` desde apps/web.

Verificado en la ficha local /sedes/4: `cloud` renderiza una nube de 26 × 26 px, con familia Material Symbols Outlined, ligaduras activas y sin transformación del nombre. Se comprobó visualmente junto al estado Nublado y se cerró la pestaña temporal sin alterar la sesión del panel administrativo. Sin publicación.

Se aprobó la prueba de permisos con y sin aprobación y se mantuvo la denegación de operaciones de administración. Pruebas enfocadas: 26 de backend y 27 de frontend; tipos correctos. Se reinició únicamente la API local del proyecto y se recargó la sesión de dueño abierta en el navegador del usuario: el menú mostró el estado y el enlace nuevo. No se abrió el trámite durante esa comprobación porque su GET actual crea un borrador; no se crearon solicitudes ni se modificaron datos de verificación. El acceso completo al panel sigue pendiente de aprobación válida. No se publicó ningún cambio.
