-- Card Payment Brick: token de tarjeta solo en memoria; nunca se guarda PAN ni CVV.
ALTER TABLE public.mp_checkout ADD COLUMN modalidad varchar(10) NOT NULL DEFAULT 'pro'
    CHECK (modalidad IN ('pro','card'));
CREATE TABLE public.mp_intento_tarjeta (
    id uuid PRIMARY KEY,
    id_checkout uuid NOT NULL REFERENCES public.mp_checkout(id) ON DELETE RESTRICT,
    huella char(64) NOT NULL,
    estado varchar(12) NOT NULL DEFAULT 'incierto'
        CHECK (estado IN ('incierto','pendiente','aprobado','rechazado')),
    payment_id varchar(30) CHECK (payment_id ~ '^[0-9]{1,30}$'),
    creado_en timestamptz NOT NULL DEFAULT now(),
    actualizado_en timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX mp_tarjeta_un_intento_activo ON public.mp_intento_tarjeta(id_checkout)
    WHERE estado <> 'rechazado';
CREATE INDEX mp_tarjeta_checkout_fecha ON public.mp_intento_tarjeta(id_checkout,creado_en DESC);
ALTER TABLE public.mp_intento_tarjeta ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON TABLE public.mp_intento_tarjeta FROM PUBLIC,anon,authenticated;
COMMENT ON TABLE public.mp_intento_tarjeta IS
    'Idempotencia durable de pagos con tarjeta. No contiene token, numero de tarjeta, CVV, correo ni documento.';
