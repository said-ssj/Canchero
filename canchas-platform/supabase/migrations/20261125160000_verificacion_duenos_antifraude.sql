-- Fase 3: Registro y verificación anti-fraude de dueños (5 capas, una dirección/un dueño, retención de pagos y panel admin)
-- AVISO LEGAL OBLIGATORIO:
-- La declaración jurada, las reglas de retención/liberación de pagos (24 h / 7 días), reembolsos ante disputas
-- y los plazos de conservación de documentos bajo la Ley N.° 29733 deben ser revisados y aprobados por un abogado
-- antes de operar en producción.

BEGIN;

-- 1. Estado de verificación y controles en public.sede
ALTER TABLE public.sede
    ADD COLUMN IF NOT EXISTS estado_verificacion text NOT NULL DEFAULT 'BORRADOR'
        CHECK (estado_verificacion IN ('BORRADOR', 'EN_REVISION', 'VERIFICADA', 'SUSPENDIDA')),
    ADD COLUMN IF NOT EXISTS verificada_en timestamptz,
    ADD COLUMN IF NOT EXISTS proxima_reverificacion_en timestamptz,
    ADD COLUMN IF NOT EXISTS tope_reservas_diarias integer,
    ADD COLUMN IF NOT EXISTS dias_retencion_pago integer NOT NULL DEFAULT 7
        CHECK (dias_retencion_pago BETWEEN 1 AND 30),
    ADD COLUMN IF NOT EXISTS direccion_normalizada text;

-- No se acredita una verificación por el solo hecho de estar activa.
-- Los registros existentes conservan BORRADOR hasta una revisión real.
UPDATE public.sede
SET direccion_normalizada = COALESCE(
    direccion_normalizada,
    NULLIF(regexp_replace(lower(btrim(COALESCE(direccion, ''))), '\s+', ' ', 'g'), '')
)
WHERE direccion_normalizada IS NULL;

CREATE INDEX IF NOT EXISTS sede_verificada_publica_idx
    ON public.sede (estado_verificacion, estado);
CREATE INDEX IF NOT EXISTS sede_direccion_norm_idx
    ON public.sede (direccion_normalizada)
    WHERE direccion_normalizada IS NOT NULL;

-- 2. Solicitudes de verificación de dueño (5 capas con borrador persistente)
CREATE TABLE IF NOT EXISTS public.verificacion_dueno_solicitud (
    id_solicitud uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_usuario uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    id_sede integer REFERENCES public.sede(id_sede) ON DELETE SET NULL,
    estado text NOT NULL DEFAULT 'BORRADOR'
        CHECK (estado IN ('BORRADOR', 'EN_REVISION', 'VERIFICADA', 'SUSPENDIDA', 'RECHAZADA')),
    paso_actual integer NOT NULL DEFAULT 0 CHECK (paso_actual BETWEEN 0 AND 5),

    -- Capa 1: Identidad persona natural / empresa + contacto
    tipo_titular text NOT NULL DEFAULT 'PERSONA_NATURAL'
        CHECK (tipo_titular IN ('PERSONA_NATURAL', 'EMPRESA')),
    dni varchar(8),
    nombres_completos text,
    ruc varchar(11),
    razon_social text,
    ruc_estado_sunat text,
    ruc_condicion_sunat text,
    ruc_actividad_economica text,
    reniec_validado boolean NOT NULL DEFAULT false,
    sunat_validado boolean NOT NULL DEFAULT false,
    telefono_contacto varchar(30),
    telefono_verificado boolean NOT NULL DEFAULT false,
    correo_contacto varchar(120),
    correo_verificado boolean NOT NULL DEFAULT false,
    archivo_dni_frente uuid REFERENCES public.archivo_seguro(id_archivo) ON DELETE SET NULL,
    archivo_dni_reverso uuid REFERENCES public.archivo_seguro(id_archivo) ON DELETE SET NULL,
    archivo_selfie_dni uuid REFERENCES public.archivo_seguro(id_archivo) ON DELETE SET NULL,

    -- Capa 2: Vínculo real con el local
    tipo_documento_local text CHECK (
        tipo_documento_local IS NULL
        OR tipo_documento_local IN ('LICENCIA_MUNICIPAL', 'TITULO_SUNARP', 'CONTRATO_ALQUILER', 'PODER_NOTARIAL')
    ),
    archivo_documento_local uuid REFERENCES public.archivo_seguro(id_archivo) ON DELETE SET NULL,

    -- Capa 3: Existencia física de la cancha
    nombre_sede text,
    direccion_declarada text,
    direccion_normalizada text,
    distrito_declarado text,
    latitud_declarada numeric(10, 7),
    longitud_declarada numeric(10, 7),
    google_maps_url text,
    codigo_foto_unico varchar(20) NOT NULL,
    archivo_foto_con_codigo uuid REFERENCES public.archivo_seguro(id_archivo) ON DELETE SET NULL,
    archivo_foto_cancha_gps uuid REFERENCES public.archivo_seguro(id_archivo) ON DELETE SET NULL,
    gps_distancia_metros integer,
    gps_dentro_tolerancia boolean,
    videollamada_fecha timestamptz,
    videollamada_enlace text,
    videollamada_estado text NOT NULL DEFAULT 'PENDIENTE'
        CHECK (videollamada_estado IN ('PENDIENTE', 'AGENDADA', 'COMPLETADA', 'NO_ASISTIO')),
    visita_presencial_estado text NOT NULL DEFAULT 'NO_PROGRAMADA'
        CHECK (visita_presencial_estado IN ('NO_PROGRAMADA', 'PENDIENTE', 'APROBADA', 'OBSERVADA')),
    visita_presencial_notas text,

    -- Capa 4: Cuenta de cobro / Yape a nombre del titular verificado
    metodo_cobro text CHECK (metodo_cobro IS NULL OR metodo_cobro IN ('CUENTA_BANCARIA', 'YAPE')),
    banco_nombre text,
    cuenta_o_cci_enmascarada text,
    cuenta_o_cci_hash varchar(64),
    yape_telefono varchar(20),
    titular_cobro_nombre text,
    titular_cobro_documento varchar(11),
    titular_coincide boolean NOT NULL DEFAULT false,

    -- Capa 5 & Revisión administrativa
    declaracion_jurada_aceptada boolean NOT NULL DEFAULT false,
    declaracion_jurada_version text,
    declaracion_jurada_aceptada_en timestamptz,
    declaracion_jurada_ip text,
    en_disputa_direccion boolean NOT NULL DEFAULT false,
    checklist_capa1_identidad boolean NOT NULL DEFAULT false,
    checklist_capa2_local boolean NOT NULL DEFAULT false,
    checklist_capa3_cancha boolean NOT NULL DEFAULT false,
    checklist_capa4_cobro boolean NOT NULL DEFAULT false,
    checklist_capa5_jurada boolean NOT NULL DEFAULT false,
    motivo_decision text,
    revisado_por uuid REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    revisado_en timestamptz,
    proxima_reverificacion_en timestamptz,
    creado_en timestamptz NOT NULL DEFAULT now(),
    actualizado_en timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS verificacion_dueno_usuario_idx
    ON public.verificacion_dueno_solicitud (id_usuario, estado);
CREATE INDEX IF NOT EXISTS verificacion_dueno_cola_idx
    ON public.verificacion_dueno_solicitud (estado, actualizado_en DESC);
CREATE INDEX IF NOT EXISTS verificacion_dueno_dir_idx
    ON public.verificacion_dueno_solicitud (direccion_normalizada)
    WHERE direccion_normalizada IS NOT NULL;

-- 3. Códigos OTP de verificación de teléfono / correo
CREATE TABLE IF NOT EXISTS public.verificacion_codigo_contacto (
    id_codigo uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_solicitud uuid NOT NULL REFERENCES public.verificacion_dueno_solicitud(id_solicitud) ON DELETE CASCADE,
    id_usuario uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE CASCADE,
    canal text NOT NULL CHECK (canal IN ('PHONE', 'EMAIL')),
    destino text NOT NULL,
    codigo_hash varchar(64) NOT NULL,
    intentos integer NOT NULL DEFAULT 0 CHECK (intentos >= 0),
    expira_en timestamptz NOT NULL,
    verificado_en timestamptz,
    creado_en timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS verificacion_codigo_lookup_idx
    ON public.verificacion_codigo_contacto (id_solicitud, canal, creado_en DESC);

-- 4. Historial inmutable de decisiones administrativas y eventos de fraude/disputa
CREATE TABLE IF NOT EXISTS public.verificacion_dueno_historial (
    id_historial bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id_solicitud uuid NOT NULL REFERENCES public.verificacion_dueno_solicitud(id_solicitud) ON DELETE RESTRICT,
    id_actor uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    rol_actor text NOT NULL,
    accion text NOT NULL,
    estado_anterior text,
    estado_nuevo text,
    motivo text,
    ip_origen text,
    creado_en timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS verificacion_historial_solicitud_idx
    ON public.verificacion_dueno_historial (id_solicitud, id_historial DESC);

-- 5. Capa 5: Retención automática de pagos al dueño (24h post-partido / 7 días sede nueva)
CREATE TABLE IF NOT EXISTS public.retencion_pago_dueno (
    id_retencion uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_reserva integer NOT NULL UNIQUE REFERENCES public.reserva(id_reserva) ON DELETE RESTRICT,
    id_sede integer NOT NULL REFERENCES public.sede(id_sede) ON DELETE RESTRICT,
    id_dueno uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    monto_bruto numeric(10, 2) NOT NULL CHECK (monto_bruto >= 0),
    monto_neto_dueno numeric(10, 2) NOT NULL CHECK (monto_neto_dueno >= 0),
    fin_partido_en timestamptz NOT NULL,
    liberable_desde timestamptz NOT NULL,
    sede_nueva_regla boolean NOT NULL DEFAULT true,
    estado text NOT NULL DEFAULT 'RETENIDO'
        CHECK (estado IN ('RETENIDO', 'EN_DISPUTA', 'LIBERADO', 'REEMBOLSADO')),
    liberado_en timestamptz,
    motivo_bloqueo text,
    creado_en timestamptz NOT NULL DEFAULT now(),
    actualizado_en timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS retencion_pago_estado_fecha_idx
    ON public.retencion_pago_dueno (estado, liberable_desde);

-- 6. Botón "Reportar problema" del jugador con reembolso garantizado y congelamiento de liquidación
CREATE TABLE IF NOT EXISTS public.reporte_problema_reserva (
    id_reporte uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    id_reserva integer NOT NULL REFERENCES public.reserva(id_reserva) ON DELETE RESTRICT,
    id_jugador uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    id_sede integer NOT NULL REFERENCES public.sede(id_sede) ON DELETE RESTRICT,
    motivo_codigo text NOT NULL
        CHECK (motivo_codigo IN ('CANCHA_NO_EXISTE', 'NO_DEJARON_ENTRAR', 'NO_COINCIDE_RESERVA', 'OTRO')),
    descripcion text NOT NULL CHECK (char_length(btrim(descripcion)) BETWEEN 10 AND 1000),
    estado text NOT NULL DEFAULT 'ABIERTO'
        CHECK (estado IN ('ABIERTO', 'EN_REVISION', 'REEMBOLSADO', 'RECHAZADO')),
    resolucion_notas text,
    resuelto_por uuid REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    resuelto_en timestamptz,
    creado_en timestamptz NOT NULL DEFAULT now(),
    UNIQUE (id_reserva, id_jugador)
);

CREATE INDEX IF NOT EXISTS reporte_problema_estado_idx
    ON public.reporte_problema_reserva (estado, creado_en DESC);

-- Seguridad RLS / privilegios mínimos: todo acceso pasa por API Spring Boot
ALTER TABLE public.verificacion_dueno_solicitud ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.verificacion_codigo_contacto ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.verificacion_dueno_historial ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.retencion_pago_dueno ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.reporte_problema_reserva ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.verificacion_dueno_solicitud,
    public.verificacion_codigo_contacto,
    public.verificacion_dueno_historial,
    public.retencion_pago_dueno,
    public.reporte_problema_reserva
    FROM PUBLIC, anon, authenticated;

REVOKE ALL ON SEQUENCE public.verificacion_dueno_historial_id_historial_seq
    FROM PUBLIC, anon, authenticated;

COMMENT ON TABLE public.verificacion_dueno_solicitud IS
    'Verificación anti-fraude de 5 capas. Declaración jurada, retenciones y protección de datos personales (Ley 29733) pendientes de revisión por abogado.';
COMMENT ON TABLE public.retencion_pago_dueno IS
    'Retención de pagos post-partido (24h estándar / 7 días sede nueva). Reglas de liquidación pendientes de revisión legal.';

COMMIT;
