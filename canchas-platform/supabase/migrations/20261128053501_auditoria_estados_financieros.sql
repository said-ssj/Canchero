-- Estados contables: ninguna solicitud administrativa equivale a un movimiento bancario.
ALTER TABLE public.reporte_problema_reserva DROP CONSTRAINT reporte_problema_reserva_estado_check;
ALTER TABLE public.reporte_problema_reserva ADD CONSTRAINT reporte_problema_reserva_estado_check
 CHECK (estado IN ('ABIERTO','EN_REVISION','REEMBOLSO_PENDIENTE','REEMBOLSADO','RECHAZADO'));
ALTER TABLE public.retencion_pago_dueno DROP CONSTRAINT retencion_pago_dueno_estado_check;
ALTER TABLE public.retencion_pago_dueno ADD CONSTRAINT retencion_pago_dueno_estado_check
 CHECK (estado IN ('RETENIDO','EN_DISPUTA','DISPONIBLE','LIBERADO','REEMBOLSADO'));
COMMENT ON COLUMN public.retencion_pago_dueno.estado IS
 'DISPONIBLE es saldo contable pendiente de liquidacion; no acredita transferencia del proveedor.';
