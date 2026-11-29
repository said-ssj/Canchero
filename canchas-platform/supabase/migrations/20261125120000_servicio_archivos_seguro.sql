-- Fase 2: Servicio de archivos seguro (base reutilizable para chat, publicaciones y verificación de dueños)
-- NOTA LEGAL (Ley N.° 29733 - Perú): Los plazos de retención, borrado y auditoría de documentos sensibles
-- (DNI, selfie, contratos, licencias) configurados con retencion_hasta deben ser revisados y aprobados
-- por un abogado antes de pasar a producción.

BEGIN;

CREATE TABLE IF NOT EXISTS public.archivo_seguro (
    id_archivo uuid PRIMARY KEY,
    id_propietario uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    contexto text NOT NULL CHECK (contexto IN ('CHAT_MESSAGE', 'COMMUNITY_POST', 'OWNER_VERIFICATION')),
    id_recurso text,
    subtipo_documento text,
    bucket text NOT NULL,
    clave_cuarentena text,
    clave_objeto text,
    sensible boolean NOT NULL DEFAULT false,
    cifrado_aplicacion boolean NOT NULL DEFAULT false,
    estado text NOT NULL DEFAULT 'pendiente' CHECK (estado IN ('pendiente', 'limpio', 'rechazado', 'eliminado')),
    motivo_rechazo text,
    mime_real text,
    extension_real text CHECK (extension_real IS NULL OR extension_real IN ('jpg', 'png', 'webp', 'pdf', 'docx')),
    tamano_declarado_bytes bigint NOT NULL CHECK (tamano_declarado_bytes > 0 AND tamano_declarado_bytes <= 10485760),
    tamano_real_bytes bigint CHECK (tamano_real_bytes IS NULL OR (tamano_real_bytes > 0 AND tamano_real_bytes <= 10485760)),
    sha256 char(64),
    ancho_px integer CHECK (ancho_px IS NULL OR ancho_px > 0),
    alto_px integer CHECK (alto_px IS NULL OR alto_px > 0),
    gps_latitud numeric(10, 7),
    gps_longitud numeric(10, 7),
    gps_capturado_en timestamptz,
    escaneo_av_estado text NOT NULL DEFAULT 'pendiente' CHECK (escaneo_av_estado IN ('pendiente', 'limpio', 'infectado', 'error')),
    escaneo_av_motor text,
    escaneo_av_firma text,
    escaneo_av_en timestamptz,
    total_chunks integer NOT NULL DEFAULT 1 CHECK (total_chunks BETWEEN 1 AND 64),
    chunks_recibidos integer NOT NULL DEFAULT 0 CHECK (chunks_recibidos >= 0),
    retencion_hasta timestamptz,
    eliminado_en timestamptz,
    eliminado_por uuid REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    motivo_eliminacion text,
    creado_en timestamptz NOT NULL DEFAULT now(),
    actualizado_en timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.archivo_auditoria_acceso (
    id_auditoria bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id_archivo uuid NOT NULL REFERENCES public.archivo_seguro(id_archivo) ON DELETE RESTRICT,
    id_usuario uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    rol_usuario text NOT NULL,
    accion text NOT NULL CHECK (accion IN (
        'UPLOAD_INIT',
        'UPLOAD_COMPLETE',
        'VIEW_URL',
        'DOWNLOAD_CONTENT',
        'VIEW_METADATA',
        'DELETE',
        'RETENTION_PURGE',
        'ACCESS_DENIED'
    )),
    ip_origen text,
    user_agent text,
    detalle text,
    creado_en timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.archivo_intento_rechazado (
    id_intento bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    id_usuario uuid REFERENCES public.usuario(id_usuario) ON DELETE SET NULL,
    ip_origen text NOT NULL,
    contexto text,
    codigo_rechazo text NOT NULL,
    detalle text,
    mime_declarado text,
    tamano_declarado_bytes bigint,
    creado_en timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS archivo_seguro_propietario_estado_idx
    ON public.archivo_seguro (id_propietario, estado);
CREATE INDEX IF NOT EXISTS archivo_seguro_contexto_recurso_idx
    ON public.archivo_seguro (contexto, id_recurso, estado);
CREATE INDEX IF NOT EXISTS archivo_seguro_estado_creado_idx
    ON public.archivo_seguro (estado, creado_en);
CREATE INDEX IF NOT EXISTS archivo_seguro_retencion_idx
    ON public.archivo_seguro (sensible, retencion_hasta)
    WHERE estado <> 'eliminado';
CREATE INDEX IF NOT EXISTS archivo_auditoria_archivo_idx
    ON public.archivo_auditoria_acceso (id_archivo, creado_en DESC);
CREATE INDEX IF NOT EXISTS archivo_intento_rechazado_ip_idx
    ON public.archivo_intento_rechazado (ip_origen, creado_en DESC);

ALTER TABLE public.archivo_seguro ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.archivo_auditoria_acceso ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.archivo_intento_rechazado ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.archivo_seguro, public.archivo_auditoria_acceso, public.archivo_intento_rechazado FROM PUBLIC, anon, authenticated;
REVOKE ALL ON SEQUENCE public.archivo_auditoria_acceso_id_auditoria_seq, public.archivo_intento_rechazado_id_intento_seq FROM PUBLIC, anon, authenticated;

COMMENT ON TABLE public.archivo_seguro IS
    'Metadatos y estado antivirus (pendiente -> limpio -> rechazado) de archivos privados. Politica de retencion Ley 29733 sujeta a revision legal.';
COMMENT ON TABLE public.archivo_auditoria_acceso IS
    'Registro de auditoria de cada visualizacion, descarga, rechazo de acceso o purga por retencion de archivos, especialmente documentos sensibles.';

-- Buckets privados en Supabase Storage (solo ejecutado si existe el esquema storage de Supabase).
DO $$
BEGIN
    IF to_regclass('storage.buckets') IS NOT NULL THEN
        INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
        VALUES (
            'canchero-private-media',
            'canchero-private-media',
            false,
            10485760,
            ARRAY[
                'image/jpeg',
                'image/png',
                'image/webp',
                'application/pdf',
                'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
                'application/octet-stream'
            ]
        )
        ON CONFLICT (id) DO UPDATE SET
            public = false,
            file_size_limit = EXCLUDED.file_size_limit;

        INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
        VALUES (
            'canchero-kyc-sensitive',
            'canchero-kyc-sensitive',
            false,
            10485760,
            ARRAY[
                'image/jpeg',
                'image/png',
                'image/webp',
                'application/pdf',
                'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
                'application/octet-stream'
            ]
        )
        ON CONFLICT (id) DO UPDATE SET
            public = false,
            file_size_limit = EXCLUDED.file_size_limit;
    END IF;
END $$;

COMMIT;
