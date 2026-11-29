BEGIN;
SET LOCAL lock_timeout = '5s';

-- ============================================================================
-- Fase 8: Campanita por sede, alertas de cancha libre y bandeja en la app
-- Tablas gestionadas exclusivamente por la API Spring; sin acceso directo del navegador.
-- ============================================================================

CREATE TABLE IF NOT EXISTS public.sede_suscripciones (
    id_suscripcion uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE CASCADE,
    sede_id integer NOT NULL REFERENCES public.sede(id_sede) ON DELETE CASCADE,
    tipos text[] NOT NULL DEFAULT ARRAY[
        'disponibilidad',
        'promociones',
        'novedades',
        'recordatorio_reserva',
        'cambios_sede'
    ]::text[],
    canal varchar(20) NOT NULL DEFAULT 'in_app' CHECK (canal IN ('in_app', 'email', 'whatsapp')),
    activa boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT sede_suscripciones_user_sede_uk UNIQUE (user_id, sede_id),
    CONSTRAINT sede_suscripciones_tipos_chk CHECK (
        tipos <@ ARRAY[
            'disponibilidad',
            'promociones',
            'novedades',
            'recordatorio_reserva',
            'cambios_sede'
        ]::text[]
    )
);

CREATE INDEX IF NOT EXISTS sede_suscripciones_sede_activa_idx
    ON public.sede_suscripciones (sede_id)
    WHERE activa = true;

CREATE TABLE IF NOT EXISTS public.alerta_disponibilidad (
    id_alerta uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE CASCADE,
    sede_id integer REFERENCES public.sede(id_sede) ON DELETE CASCADE,
    distrito varchar(120),
    deporte varchar(80),
    fecha date NOT NULL,
    hora_inicio time NOT NULL,
    hora_fin time NOT NULL,
    canal varchar(20) NOT NULL DEFAULT 'in_app' CHECK (canal IN ('in_app', 'email', 'whatsapp')),
    activa boolean NOT NULL DEFAULT true,
    ultimo_aviso_en timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT alerta_disponibilidad_rango_chk CHECK (hora_fin > hora_inicio),
    CONSTRAINT alerta_disponibilidad_objetivo_chk CHECK (
        sede_id IS NOT NULL OR (distrito IS NOT NULL AND btrim(distrito) <> '')
    )
);

CREATE INDEX IF NOT EXISTS alerta_disponibilidad_user_idx
    ON public.alerta_disponibilidad (user_id, activa, fecha);

CREATE INDEX IF NOT EXISTS alerta_disponibilidad_match_idx
    ON public.alerta_disponibilidad (fecha, sede_id)
    WHERE activa = true;

CREATE TABLE IF NOT EXISTS public.notificacion_usuario (
    id_notificacion uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE CASCADE,
    sede_id integer REFERENCES public.sede(id_sede) ON DELETE SET NULL,
    tipo varchar(32) NOT NULL CHECK (
        tipo IN (
            'disponibilidad',
            'promociones',
            'novedades',
            'recordatorio_reserva',
            'cambios_sede'
        )
    ),
    canal varchar(20) NOT NULL DEFAULT 'in_app' CHECK (canal IN ('in_app', 'email', 'whatsapp')),
    clave_agrupacion varchar(160) NOT NULL,
    titulo varchar(160) NOT NULL,
    mensaje text NOT NULL,
    enlace varchar(240),
    eventos_agrupados integer NOT NULL DEFAULT 1 CHECK (eventos_agrupados >= 1),
    leida boolean NOT NULL DEFAULT false,
    leida_en timestamptz,
    fecha_lima date NOT NULL DEFAULT ((now() AT TIME ZONE 'America/Lima')::date),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS notificacion_usuario_inbox_idx
    ON public.notificacion_usuario (user_id, created_at DESC);

CREATE INDEX IF NOT EXISTS notificacion_usuario_unread_idx
    ON public.notificacion_usuario (user_id, leida)
    WHERE leida = false;

CREATE INDEX IF NOT EXISTS notificacion_usuario_daily_idx
    ON public.notificacion_usuario (user_id, fecha_lima);

CREATE INDEX IF NOT EXISTS notificacion_usuario_group_idx
    ON public.notificacion_usuario (user_id, tipo, clave_agrupacion, created_at DESC)
    WHERE leida = false;

ALTER TABLE public.sede_suscripciones ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.alerta_disponibilidad ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.notificacion_usuario ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.sede_suscripciones, public.alerta_disponibilidad, public.notificacion_usuario
    FROM PUBLIC;

DO $$
DECLARE
    role_name text;
BEGIN
    FOREACH role_name IN ARRAY ARRAY['anon', 'authenticated'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format(
                'REVOKE ALL ON public.sede_suscripciones, public.alerta_disponibilidad, public.notificacion_usuario FROM %I',
                role_name
            );
        END IF;
    END LOOP;
END $$;

COMMENT ON TABLE public.sede_suscripciones IS
    'Suscripciones a alertas de sedes por usuario (campanita por sede). Acceso exclusivo mediante API Spring.';
COMMENT ON TABLE public.alerta_disponibilidad IS
    'Alertas configuradas por usuarios autenticados: Avísame cuando haya cancha libre.';
COMMENT ON TABLE public.notificacion_usuario IS
    'Bandeja interna de notificaciones con agrupación anti-spam y límite diario por usuario.';

COMMIT;
