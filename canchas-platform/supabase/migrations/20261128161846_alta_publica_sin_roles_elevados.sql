-- El alta pública siempre crea jugadores. El rol de dueño depende de la revisión antifraude.
-- No modifica cuentas, contraseñas ni vinculaciones ya existentes.
BEGIN;
SET LOCAL lock_timeout='3s';
CREATE OR REPLACE FUNCTION public.handle_new_user()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path = pg_catalog, public
AS $function$
DECLARE
  v_existing_id uuid;
  v_full_name text;
  v_first_name text;
  v_last_name text;
  v_space_pos int;
  v_avatar text;
  v_rol_id int;
BEGIN
  -- Extraer nombre y apellido de la metadata de Google o signup
  v_full_name := TRIM(COALESCE(
    NEW.raw_user_meta_data->>'nombre',
    NEW.raw_user_meta_data->>'full_name',
    NEW.raw_user_meta_data->>'name',
    'Usuario'
  ));

  v_avatar := COALESCE(NEW.raw_user_meta_data->>'avatar_url', NEW.raw_user_meta_data->>'picture');

  -- Si trae nombre completo compuesto, separar primer nombre y apellido
  v_space_pos := POSITION(' ' IN v_full_name);
  IF v_space_pos > 0 AND COALESCE(NEW.raw_user_meta_data->>'apellido', '') = '' THEN
    v_first_name := SUBSTRING(v_full_name FROM 1 FOR v_space_pos - 1);
    v_last_name := SUBSTRING(v_full_name FROM v_space_pos + 1);
  ELSE
    v_first_name := v_full_name;
    v_last_name := COALESCE(NEW.raw_user_meta_data->>'apellido', '');
  END IF;

  -- 1. Si el correo ya existe en public.usuario:
  SELECT id_usuario INTO v_existing_id
  FROM public.usuario
  WHERE LOWER(correo) = LOWER(NEW.email)
  LIMIT 1;

  IF v_existing_id IS NOT NULL THEN
    -- La API valida la contraseña de Canchero antes de vincular una cuenta existente.
    -- El alta de Supabase no concede esa vinculación automáticamente.
    RETURN NEW;
  END IF;

  -- Ninguna metadata del navegador decide permisos ni IDs de roles.
  SELECT id_rol INTO v_rol_id FROM public.rol
  WHERE lower(nombre) IN ('cliente','jugador','player','user') AND estado='A'
  ORDER BY CASE lower(nombre) WHEN 'cliente' THEN 0 WHEN 'jugador' THEN 1 WHEN 'player' THEN 2 ELSE 3 END
  LIMIT 1;
  IF v_rol_id IS NULL THEN
    RAISE EXCEPTION 'No hay un rol público de jugador activo; no se creó la cuenta';
  END IF;

  -- 2. Si es usuario nuevo:
  INSERT INTO public.usuario (
    id_usuario, id_rol, nombre, apellido, correo, password_hash, telefono, usucre, pccre, feccre, estado
  ) VALUES (
    NEW.id,
    v_rol_id,
    v_first_name,
    v_last_name,
    NEW.email,
    CASE WHEN NEW.raw_app_meta_data->>'provider' = 'google' THEN 'oauth:google' ELSE '' END,
    COALESCE(NEW.raw_user_meta_data->>'telefono', ''),
    'AUTH_SIGNUP', 'WEBAPP', NOW(), 'A'
  )
  ON CONFLICT (id_usuario) DO NOTHING;

  -- Crear registro en public.cliente
  INSERT INTO public.cliente (
    id_cliente, id_usuario, tipo_documento, numero_documento, nombres, apellidos, telefono, correo, usucre, pccre, feccre, estado
  ) VALUES (
    NEW.id,
    NEW.id,
    'DNI',
    COALESCE(NEW.raw_user_meta_data->>'dni', '00000000'),
    v_first_name,
    v_last_name,
    COALESCE(NEW.raw_user_meta_data->>'telefono', ''),
    NEW.email,
    'AUTH_SIGNUP', 'WEBAPP', NOW(), 'A'
  )
  ON CONFLICT (id_cliente) DO NOTHING;

  -- Si es Google, registrar en usuario_auth_google
  IF (NEW.raw_app_meta_data->>'provider' = 'google') THEN
    INSERT INTO public.usuario_auth_google (id_auth, id_usuario)
    VALUES (NEW.id, NEW.id)
    ON CONFLICT (id_auth) DO NOTHING;
  END IF;

  -- Si trae foto de Google, registrar en perfil_jugador
  IF v_avatar IS NOT NULL AND v_avatar <> '' THEN
    INSERT INTO public.perfil_jugador (id_usuario, foto)
    VALUES (NEW.id, v_avatar)
    ON CONFLICT (id_usuario) DO NOTHING;
  END IF;

  RETURN NEW;
END;
$function$;

REVOKE ALL ON FUNCTION public.handle_new_user() FROM PUBLIC, anon, authenticated;
COMMIT;
