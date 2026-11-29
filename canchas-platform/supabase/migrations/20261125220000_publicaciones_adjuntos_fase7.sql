BEGIN;
SET LOCAL lock_timeout = '5s';

-- Permitir publicaciones que contengan solo adjuntos seguros de Fase 2 (imágenes o documentos)
ALTER TABLE public.publicacion_perfil
    DROP CONSTRAINT IF EXISTS publicacion_contenido,
    ADD COLUMN IF NOT EXISTS actualizado_en timestamptz;

CREATE TABLE IF NOT EXISTS public.publicacion_perfil_adjunto (
    id_publicacion uuid NOT NULL REFERENCES public.publicacion_perfil(id_publicacion) ON DELETE CASCADE,
    id_archivo uuid NOT NULL UNIQUE REFERENCES public.archivo_seguro(id_archivo) ON DELETE RESTRICT,
    orden smallint NOT NULL DEFAULT 0 CHECK (orden >= 0 AND orden < 5),
    texto_alternativo varchar(200) NOT NULL DEFAULT '',
    creado_en timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id_publicacion, id_archivo)
);

CREATE INDEX IF NOT EXISTS publicacion_perfil_adjunto_post_idx
    ON public.publicacion_perfil_adjunto (id_publicacion, orden);

ALTER TABLE public.publicacion_perfil_adjunto ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.publicacion_perfil_adjunto FROM PUBLIC;

DO $$
DECLARE
    role_name text;
BEGIN
    FOREACH role_name IN ARRAY ARRAY['anon', 'authenticated'] LOOP
        IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = role_name) THEN
            EXECUTE format('REVOKE ALL ON public.publicacion_perfil_adjunto FROM %I', role_name);
        END IF;
    END LOOP;
END $$;

COMMENT ON TABLE public.publicacion_perfil_adjunto IS
    'Adjuntos seguros (Fase 2) asociados a publicaciones de perfil con texto alternativo opcional (máx. 5).';

COMMIT;
