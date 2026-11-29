-- PUBLIC_IMAGE es exclusivamente para fotos que el usuario decide publicar, nunca documentos KYC.
ALTER TABLE public.archivo_seguro DROP CONSTRAINT archivo_seguro_contexto_check;
ALTER TABLE public.archivo_seguro ADD CONSTRAINT archivo_seguro_contexto_check
 CHECK (contexto IN ('CHAT_MESSAGE','COMMUNITY_POST','OWNER_VERIFICATION','PUBLIC_IMAGE'));
