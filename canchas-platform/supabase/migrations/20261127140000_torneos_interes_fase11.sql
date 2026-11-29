BEGIN;

CREATE TABLE IF NOT EXISTS public.torneo_interes (
    id_interes uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    correo varchar(160) NOT NULL,
    correo_normalizado varchar(160) NOT NULL,
    deporte varchar(60) NOT NULL,
    id_usuario uuid REFERENCES public.usuario(id_usuario) ON DELETE SET NULL,
    creado_en timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT torneo_interes_correo_deporte_uniq UNIQUE (correo_normalizado, deporte)
);

CREATE INDEX IF NOT EXISTS torneo_interes_creado_idx
    ON public.torneo_interes (creado_en DESC);

ALTER TABLE public.torneo_interes ENABLE ROW LEVEL SECURITY;

REVOKE ALL ON public.torneo_interes FROM PUBLIC, anon, authenticated;

COMMIT;
