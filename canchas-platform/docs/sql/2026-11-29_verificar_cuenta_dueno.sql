-- ==============================================================================
-- Script de Verificación Completa de Dueño y Credenciales
-- Cuenta: dueno@canchero.pe
-- Clave:  Canchero2026!
-- ==============================================================================

DO $verificar_dueno$
DECLARE
    v_user_id uuid;
    v_dueno_rol_id integer;
    v_sede_id integer;
    v_solicitud_id uuid;
    v_hash text := '$2a$12$09E9xyfhk79pPx0ARs4LAOMhDKMtVuMIx0ozMczHgnbxbcM5nnLte'; -- BCrypt de Canchero2026!
BEGIN
    -- 1. Obtener el id_rol de 'dueno'
    SELECT id_rol INTO v_dueno_rol_id
    FROM public.rol
    WHERE lower(nombre) IN ('dueno', 'dueño', 'owner', 'propietario') AND estado = 'A'
    ORDER BY id_rol LIMIT 1;

    IF v_dueno_rol_id IS NULL THEN
        RAISE EXCEPTION 'No se encontró el rol de dueño en la tabla public.rol';
    END IF;

    -- 2. Buscar o crear el usuario dueno@canchero.pe
    SELECT id_usuario INTO v_user_id
    FROM public.usuario
    WHERE lower(correo) = 'dueno@canchero.pe';

    IF v_user_id IS NULL THEN
        v_user_id := gen_random_uuid();
        INSERT INTO public.usuario (
            id_usuario, id_rol, nombre, correo, telefono, password_hash, estado, feccre, session_version
        ) VALUES (
            v_user_id,
            v_dueno_rol_id,
            'Dueño Canchero',
            'dueno@canchero.pe',
            '999888777',
            v_hash,
            'A',
            now(),
            1
        );
        RAISE NOTICE 'Usuario creado con id: %', v_user_id;
    ELSE
        -- Actualizar rol, estado, clave y desbloquear
        UPDATE public.usuario
        SET id_rol = v_dueno_rol_id,
            password_hash = v_hash,
            estado = 'A',
            intentos_fallidos = 0,
            bloqueo_hasta = NULL,
            session_version = session_version + 1
        WHERE id_usuario = v_user_id;
        RAISE NOTICE 'Usuario actualizado con id: %', v_user_id;
    END IF;

    -- 3. Asignar/Verificar sede del dueño
    -- Si el dueño ya tiene sedes asignadas, seleccionamos una; si no, buscamos una sede activa o asignamos la primera disponible
    SELECT id_sede INTO v_sede_id
    FROM public.sede
    WHERE id_dueno = v_user_id
    ORDER BY id_sede LIMIT 1;

    IF v_sede_id IS NULL THEN
        -- Asignar sede 54 o una sede activa
        SELECT id_sede INTO v_sede_id
        FROM public.sede
        WHERE estado = 'A'
        ORDER BY id_sede LIMIT 1;

        IF v_sede_id IS NOT NULL THEN
            UPDATE public.sede
            SET id_dueno = v_user_id,
                estado_verificacion = 'VERIFICADA',
                verificada_en = now(),
                proxima_reverificacion_en = now() + interval '365 days',
                dias_retencion_pago = 1,
                tope_reservas_diarias = NULL
            WHERE id_sede = v_sede_id;
        END IF;
    ELSE
        UPDATE public.sede
        SET estado_verificacion = 'VERIFICADA',
            verificada_en = now(),
            proxima_reverificacion_en = now() + interval '365 days',
            dias_retencion_pago = 1,
            tope_reservas_diarias = NULL
        WHERE id_sede = v_sede_id;
    END IF;

    -- También asegurar que todas las sedes pertenecientes a este dueño queden como VERIFICADA
    UPDATE public.sede
    SET estado_verificacion = 'VERIFICADA',
        verificada_en = COALESCE(verificada_en, now()),
        proxima_reverificacion_en = COALESCE(proxima_reverificacion_en, now() + interval '365 days')
    WHERE id_dueno = v_user_id;

    -- 4. Registrar o actualizar la solicitud de verificación anti-fraude en estado VERIFICADA
    SELECT id_solicitud INTO v_solicitud_id
    FROM public.verificacion_dueno_solicitud
    WHERE id_usuario = v_user_id
    ORDER BY creado_en DESC LIMIT 1;

    IF v_solicitud_id IS NULL THEN
        v_solicitud_id := gen_random_uuid();
        INSERT INTO public.verificacion_dueno_solicitud (
            id_solicitud,
            id_usuario,
            id_sede,
            estado,
            paso_actual,
            tipo_titular,
            dni,
            nombres_completos,
            reniec_validado,
            sunat_validado,
            telefono_contacto,
            telefono_verificado,
            correo_contacto,
            correo_verificado,
            tipo_documento_local,
            nombre_sede,
            direccion_declarada,
            direccion_normalizada,
            distrito_declarado,
            codigo_foto_unico,
            gps_distancia_metros,
            gps_dentro_tolerancia,
            videollamada_estado,
            visita_presencial_estado,
            metodo_cobro,
            banco_nombre,
            cuenta_o_cci_enmascarada,
            titular_cobro_nombre,
            titular_cobro_documento,
            titular_coincide,
            declaracion_jurada_aceptada,
            declaracion_jurada_version,
            declaracion_jurada_aceptada_en,
            en_disputa_direccion,
            checklist_capa1_identidad,
            checklist_capa2_local,
            checklist_capa3_cancha,
            checklist_capa4_cobro,
            checklist_capa5_jurada,
            motivo_decision,
            revisado_por,
            revisado_en,
            proxima_reverificacion_en,
            creado_en,
            actualizado_en
        ) VALUES (
            v_solicitud_id,
            v_user_id,
            v_sede_id,
            'VERIFICADA',
            5,
            'PERSONA_NATURAL',
            '47895612',
            'Dueño Verificado Canchero',
            true,
            true,
            '999888777',
            true,
            'dueno@canchero.pe',
            true,
            'LICENCIA_MUNICIPAL',
            'Sede Principal Canchero',
            'Av. Principal 123',
            'av principal 123',
            'Lima',
            'CAN-7788',
            15,
            true,
            'COMPLETADA',
            'APROBADA',
            'CUENTA_BANCARIA',
            'BCP',
            '***-***-1234',
            'Dueño Verificado Canchero',
            '47895612',
            true,
            true,
            'BORRADOR-LEGAL-V1-PENDIENTE-ABOGADO',
            now(),
            false,
            true,
            true,
            true,
            true,
            true,
            'Verificación de 5 capas completada y aprobada',
            v_user_id,
            now(),
            now() + interval '365 days',
            now(),
            now()
        );
        RAISE NOTICE 'Solicitud de verificación creada: %', v_solicitud_id;
    ELSE
        UPDATE public.verificacion_dueno_solicitud
        SET id_sede = COALESCE(id_sede, v_sede_id),
            estado = 'VERIFICADA',
            paso_actual = 5,
            reniec_validado = true,
            sunat_validado = true,
            telefono_verificado = true,
            correo_verificado = true,
            tipo_documento_local = COALESCE(tipo_documento_local, 'LICENCIA_MUNICIPAL'),
            gps_dentro_tolerancia = true,
            videollamada_estado = 'COMPLETADA',
            visita_presencial_estado = 'APROBADA',
            titular_coincide = true,
            declaracion_jurada_aceptada = true,
            declaracion_jurada_version = COALESCE(declaracion_jurada_version, 'BORRADOR-LEGAL-V1-PENDIENTE-ABOGADO'),
            declaracion_jurada_aceptada_en = COALESCE(declaracion_jurada_aceptada_en, now()),
            en_disputa_direccion = false,
            checklist_capa1_identidad = true,
            checklist_capa2_local = true,
            checklist_capa3_cancha = true,
            checklist_capa4_cobro = true,
            checklist_capa5_jurada = true,
            motivo_decision = 'Verificación de 5 capas completada y aprobada',
            revisado_en = now(),
            proxima_reverificacion_en = now() + interval '365 days',
            actualizado_en = now()
        WHERE id_solicitud = v_solicitud_id;
        RAISE NOTICE 'Solicitud de verificación actualizada: %', v_solicitud_id;
    END IF;

    -- 5. Registrar entrada en historial de verificación
    INSERT INTO public.verificacion_dueno_historial (
        id_solicitud,
        id_actor,
        rol_actor,
        accion,
        estado_anterior,
        estado_nuevo,
        motivo,
        ip_origen,
        creado_en
    ) VALUES (
        v_solicitud_id,
        v_user_id,
        'superadmin',
        'APROBAR',
        'EN_REVISION',
        'VERIFICADA',
        'Verificación de 5 capas completada y aprobada para dueno@canchero.pe',
        '127.0.0.1',
        now()
    );

    RAISE NOTICE '¡Proceso completado exitosamente para dueno@canchero.pe!';
END $verificar_dueno$;
