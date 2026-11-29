# Nombre de Canchero en el acceso de Google

La direccion `<project-id>.supabase.co` del selector de cuentas es el dominio publico del servidor de autenticacion. No es una clave ni revela `service_role`, el secreto JWT o la clave privada de Google. Ocultarla en el codigo Angular o cambiar la URL de retorno por una direccion arbitraria rompe OAuth y no cambia lo que Google presenta.

Para mostrar la marca se configura Google Auth Platform, Branding: nombre Canchero, logo, pagina principal y enlaces de privacidad/terminos. La verificacion de marca depende de Google y puede tardar varios dias. Para cambiar tambien el dominio que muestra el selector, Supabase recomienda un dominio propio de autenticacion, por ejemplo `auth.<dominio-propio>`, y actualizar los callbacks autorizados de Google a ese dominio.

No se ha contratado ni configurado un dominio adicional, ni se han cambiado credenciales o callbacks en esta correccion. El dominio del proyecto que aparece en la captura es publico; no hace falta rotar secretos por esa captura.

Fuente oficial: https://supabase.com/docs/guides/auth/social-sign-in/auth-google#setup-consent-screen-branding
