BEGIN;
SET LOCAL lock_timeout = '5s';

-- ============================================================================
-- Fase 9: Libro de Reclamaciones Virtual (Ley N.° 29571 / D.S. N.° 011-2011-PCM)
-- Gestionado exclusivamente mediante la API Spring; sin acceso directo del navegador.
-- ============================================================================

CREATE SEQUENCE IF NOT EXISTS public.libro_reclamaciones_seq
    START WITH 1
    INCREMENT BY 1;

CREATE TABLE IF NOT EXISTS public.libro_reclamaciones (
    id_hoja uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    codigo_hoja varchar(32) NOT NULL UNIQUE,
    id_usuario uuid REFERENCES public.usuario(id_usuario) ON DELETE SET NULL,
    fecha_registro timestamptz NOT NULL DEFAULT now(),
    fecha_limite_respuesta date NOT NULL,
    consumidor_nombres varchar(160) NOT NULL,
    tipo_documento varchar(20) NOT NULL CHECK (tipo_documento IN ('DNI', 'CE', 'PASAPORTE', 'RUC')),
    numero_documento varchar(20) NOT NULL,
    domicilio varchar(240) NOT NULL,
    telefono varchar(24) NOT NULL,
    correo varchar(160) NOT NULL,
    es_menor boolean NOT NULL DEFAULT false,
    padre_tutor varchar(160),
    bien_contratado varchar(20) NOT NULL CHECK (bien_contratado IN ('SERVICIO', 'PRODUCTO')),
    monto_reclamado numeric(10, 2),
    codigo_reserva varchar(64),
    descripcion_bien varchar(300) NOT NULL,
    tipo_hoja varchar(20) NOT NULL CHECK (tipo_hoja IN ('RECLAMO', 'QUEJA')),
    detalle text NOT NULL,
    pedido text NOT NULL,
    estado varchar(24) NOT NULL DEFAULT 'RECIBIDO' CHECK (estado IN ('RECIBIDO', 'EN_REVISION', 'RESPONDIDO')),
    respuesta_proveedor text,
    respondido_en timestamptz,
    ip_origen varchar(64),
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS libro_reclamaciones_usuario_idx
    ON public.libro_reclamaciones (id_usuario, created_at DESC);

CREATE INDEX IF NOT EXISTS libro_reclamaciones_codigo_idx
    ON public.libro_reclamaciones (codigo_hoja);

ALTER TABLE public.libro_reclamaciones ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.libro_reclamaciones FROM PUBLIC;
REVOKE ALL ON SEQUENCE public.libro_reclamaciones_seq FROM PUBLIC;

DO $$
DECLARE
    role_name text;
BEGIN
    FOREACH role_name IN ARRAY ARRAY['anon', 'authenticated'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('REVOKE ALL ON public.libro_reclamaciones FROM %I', role_name);
            EXECUTE format('REVOKE ALL ON SEQUENCE public.libro_reclamaciones_seq FROM %I', role_name);
        END IF;
    END LOOP;
END $$;

COMMENT ON TABLE public.libro_reclamaciones IS
    'Hojas de reclamación virtual conforme a Ley 29571 / Ley 31435 (15 días hábiles). Pendiente de revisión legal.';

COMMIT;
