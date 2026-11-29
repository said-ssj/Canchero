BEGIN;
SET LOCAL lock_timeout = '5s';

-- 1. Permitir mensajes solo con adjuntos o marcados como eliminados (hasta 4000 caracteres),
-- más marcas temporales reales de entrega, lectura y eliminación para todos.
DO $$
DECLARE
    constraint_row record;
BEGIN
    FOR constraint_row IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'public.chat_mensaje'::regclass
          AND contype = 'c'
          AND pg_get_constraintdef(oid) ILIKE '%contenido%'
    LOOP
        EXECUTE format('ALTER TABLE public.chat_mensaje DROP CONSTRAINT IF EXISTS %I', constraint_row.conname);
    END LOOP;
END $$;

ALTER TABLE public.chat_mensaje
    ADD CONSTRAINT chat_mensaje_contenido_max_check CHECK (char_length(contenido) <= 4000),
    ADD COLUMN IF NOT EXISTS entregado_en timestamptz,
    ADD COLUMN IF NOT EXISTS visto_en timestamptz,
    ADD COLUMN IF NOT EXISTS eliminado_para_todos_en timestamptz,
    ADD COLUMN IF NOT EXISTS eliminado_para_todos_por uuid REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT;

-- Los mensajes históricos no tienen una hora de entrega/lectura comprobable.
-- Permanecen sin marca hasta un evento real; la creación no acredita entrega.

-- 2. Relación de adjuntos limpios de Fase 2 vinculados a mensajes de chat (máx. 5 por mensaje validado en backend)
CREATE TABLE IF NOT EXISTS public.chat_mensaje_adjunto (
    id_mensaje bigint NOT NULL REFERENCES public.chat_mensaje(id_mensaje) ON DELETE CASCADE,
    id_archivo uuid NOT NULL UNIQUE REFERENCES public.archivo_seguro(id_archivo) ON DELETE RESTRICT,
    orden smallint NOT NULL DEFAULT 0 CHECK (orden >= 0 AND orden < 5),
    creado_en timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id_mensaje, id_archivo)
);

CREATE INDEX IF NOT EXISTS chat_mensaje_adjunto_mensaje_idx
    ON public.chat_mensaje_adjunto (id_mensaje, orden);

-- 3. Eliminación individual ("Eliminar para mí") sin alterar el historial del otro usuario
CREATE TABLE IF NOT EXISTS public.chat_mensaje_oculto (
    id_mensaje bigint NOT NULL REFERENCES public.chat_mensaje(id_mensaje) ON DELETE CASCADE,
    id_usuario uuid NOT NULL REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    oculto_en timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (id_mensaje, id_usuario)
);

CREATE INDEX IF NOT EXISTS chat_mensaje_oculto_usuario_idx
    ON public.chat_mensaje_oculto (id_usuario, id_mensaje);

-- 4. Preferencia de privacidad de confirmaciones de lectura (regla recíproca)
CREATE TABLE IF NOT EXISTS public.chat_preferencia_usuario (
    id_usuario uuid PRIMARY KEY REFERENCES public.usuario(id_usuario) ON DELETE RESTRICT,
    confirmaciones_lectura boolean NOT NULL DEFAULT true,
    actualizada_en timestamptz NOT NULL DEFAULT now()
);

-- 5. RLS y privilegios mínimos: todo acceso pasa por API Spring Boot
ALTER TABLE public.chat_mensaje_adjunto ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.chat_mensaje_oculto ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.chat_preferencia_usuario ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.chat_mensaje_adjunto,
    public.chat_mensaje_oculto,
    public.chat_preferencia_usuario
    FROM PUBLIC, anon, authenticated;

COMMENT ON TABLE public.chat_mensaje_adjunto IS
    'Adjuntos seguros (Fase 2) asociados a mensajes privados del chat.';
COMMENT ON TABLE public.chat_mensaje_oculto IS
    'Mensajes ocultos de forma individual ("Eliminar para mí").';
COMMENT ON TABLE public.chat_preferencia_usuario IS
    'Preferencias de privacidad del chat, incluyendo confirmaciones de lectura recíprocas.';

COMMIT;
