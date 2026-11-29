-- ==============================================================================
-- CANCHERO — Script de Carga de 40 Productos para Sedes Deportivas
-- Categorías:
--   1: Bebidas Rehidratantes (15 productos)
--   2: Snacks y Aperitivos (15 productos)
--   3: Indumentaria Menor y Equipamiento Deportivo (10 productos)
-- Asocia inventario inicial mediante Kardex para todas las sedes activas.
-- ==============================================================================

BEGIN;
SET LOCAL lock_timeout = '10s';
SET LOCAL statement_timeout = '60s';

DO $seed_productos$
DECLARE
    r_sede RECORD;
    r_prod RECORD;
    v_id_prod integer;
    v_fecha timestamp := timezone('America/Lima', now());
    v_cod_prefix text;
BEGIN
    -- Asegurar existencia de categorías requeridas
    INSERT INTO public.categoria_producto (id_categoria, nombre, descripcion, estado, usucre, pccre, feccre)
    VALUES
        (1, 'Bebidas Rehidratantes', 'Bebidas isotónicas, energéticas y agua de mesa', 'A', 'SEED_SCRIPT', 'MIGRATION', v_fecha),
        (2, 'Snacks y Aperitivos', 'Barras de proteína, frutos secos y snacks', 'A', 'SEED_SCRIPT', 'MIGRATION', v_fecha),
        (3, 'Indumentaria y Equipamiento', 'Chalecos, guantes, balones, canilleras y accesorios deportivos', 'A', 'SEED_SCRIPT', 'MIGRATION', v_fecha)
    ON CONFLICT (id_categoria) DO UPDATE
        SET estado = 'A',
            nombre = EXCLUDED.nombre;

    -- Asegurar tipo de movimiento 'Compra a Proveedor'
    INSERT INTO public.tipo_movimiento_inv (id_tipo_mov_inv, nombre, signo, estado, usucre, pccre, feccre)
    VALUES (1, 'Compra a Proveedor', 1, 'A', 'SEED_SCRIPT', 'MIGRATION', v_fecha)
    ON CONFLICT (id_tipo_mov_inv) DO UPDATE
        SET estado = 'A',
            signo = 1;

    -- Tabla temporal con la definición de los 40 productos
    CREATE TEMP TABLE tmp_catalogo_40 (
        item_no integer,
        id_categoria integer,
        codigo_base text,
        nombre text,
        precio_compra numeric(10,2),
        precio_venta numeric(10,2),
        stock_inicial integer,
        stock_minimo integer
    ) ON COMMIT DROP;

    INSERT INTO tmp_catalogo_40 VALUES
        -- ==================== 15 BEBIDAS ====================
        (1, 1, 'BEB-GAT-AZU', 'Gatorade Blue Cool 500ml', 2.80, 4.50, 48, 10),
        (2, 1, 'BEB-GAT-MAN', 'Gatorade Mandarina 500ml', 2.80, 4.50, 48, 10),
        (3, 1, 'BEB-GAT-LIM', 'Gatorade Lima Limón 500ml', 2.80, 4.50, 36, 10),
        (4, 1, 'BEB-GAT-MAR', 'Gatorade Berry 500ml', 2.80, 4.50, 36, 10),
        (5, 1, 'BEB-POW-MON', 'Powerade Mountain Blast 500ml', 2.70, 4.50, 40, 10),
        (6, 1, 'BEB-POW-NAR', 'Powerade Naranja 500ml', 2.70, 4.50, 30, 8),
        (7, 1, 'BEB-SPO-MAN', 'Sporade Mandarina 500ml', 2.00, 3.50, 48, 12),
        (8, 1, 'BEB-SPO-MAR', 'Sporade Maracuyá 500ml', 2.00, 3.50, 36, 10),
        (9, 1, 'BEB-SPO-BLU', 'Sporade Blueberry 500ml', 2.00, 3.50, 36, 10),
        (10, 1, 'BEB-AGU-MAT', 'Agua San Mateo Mineral sin gas 600ml', 1.50, 2.50, 60, 15),
        (11, 1, 'BEB-AGU-MATG', 'Agua San Mateo con gas 600ml', 1.60, 2.80, 30, 8),
        (12, 1, 'BEB-AGU-CIE', 'Agua Cielo 625ml', 1.20, 2.00, 60, 15),
        (13, 1, 'BEB-RED-BUL', 'Red Bull Energy Drink 250ml', 5.50, 9.00, 30, 6),
        (14, 1, 'BEB-MON-ENE', 'Monster Energy Original 473ml', 6.00, 9.50, 24, 6),
        (15, 1, 'BEB-VOL-ENE', 'Volt Energizante Maca Negra 300ml', 1.80, 3.00, 40, 10),

        -- ==================== 15 SNACKS ====================
        (16, 2, 'SNK-BAR-PRO1', 'Barra Proteica Wild Protein Chocolate 45g', 4.50, 7.50, 25, 5),
        (17, 2, 'SNK-BAR-PRO2', 'Barra Proteica Herbalife Vainilla Almendra', 5.00, 8.50, 20, 5),
        (18, 2, 'SNK-BAR-CER', 'Barra de Cereal y Avena Quaker Frutos Rojos', 1.20, 2.50, 40, 8),
        (19, 2, 'SNK-FRU-SEC', 'Mix Frutos Secos y Semillas Valle Alto 70g', 3.20, 5.50, 30, 6),
        (20, 2, 'SNK-MAN-SAL', 'Maní Salado Tostado Karinto 100g', 1.50, 2.80, 40, 8),
        (21, 2, 'SNK-MAN-CON', 'Maní Confitado Crocante Karinto 80g', 1.50, 2.80, 30, 6),
        (22, 2, 'SNK-PAP-LAY', 'Papas Lays Clásicas 85g', 2.60, 4.00, 35, 8),
        (23, 2, 'SNK-PAP-OND', 'Papas Lays Onduladas Picantes 80g', 2.60, 4.00, 25, 6),
        (24, 2, 'SNK-DOR-QUE', 'Doritos Mega Queso 85g', 2.60, 4.00, 35, 8),
        (25, 2, 'SNK-CHI-TOR', 'Chizitos Fiesta Snacks 80g', 1.80, 3.00, 30, 6),
        (26, 2, 'SNK-GAL-MOR', 'Galleta Morochas Paquete Familiar 6 un.', 2.20, 3.80, 25, 6),
        (27, 2, 'SNK-GAL-ORE', 'Galletas Oreo Original 108g', 2.00, 3.50, 30, 8),
        (28, 2, 'SNK-GAL-CLU', 'Galletas Club Social Original 6 un.', 2.00, 3.50, 30, 8),
        (29, 2, 'SNK-PLA-CRO', 'Plátano Chifle Salado Inka Chips 75g', 2.50, 4.20, 25, 6),
        (30, 2, 'SNK-CHO-SUB', 'Chocolate Sublime Clásico 30g', 1.50, 2.50, 50, 10),

        -- ==================== 10 INDUMENTARIA Y EQUIPAMIENTO ====================
        (31, 3, 'EQU-BAL-FUT5', 'Balón de Fútbol N° 5 Pro Match Cuero Sintético', 45.00, 75.00, 10, 2),
        (32, 3, 'EQU-BAL-FUT4', 'Balón de Futsal Medio Pique N° 4', 40.00, 70.00, 8, 2),
        (33, 3, 'EQU-CHA-VER', 'Set de 6 Chalecos de Entrenamiento Verde Flúor', 24.00, 45.00, 6, 1),
        (34, 3, 'EQU-CHA-NAR', 'Set de 6 Chalecos de Entrenamiento Naranja Flúor', 24.00, 45.00, 6, 1),
        (35, 3, 'EQU-GUA-ARQ', 'Guantes de Arquero Palma Látex Grip Talla 8-10', 35.00, 60.00, 8, 2),
        (36, 3, 'EQU-CAN-PRO', 'Canilleras de Protección Rígidas con Tobillera', 15.00, 28.00, 12, 3),
        (37, 3, 'EQU-MED-FUT', 'Medias de Fútbol Antideslizantes Pro Grip', 8.00, 16.00, 24, 4),
        (38, 3, 'EQU-INF-MAN', 'Inflador Manual de Mano con Aguja Metálica', 7.50, 15.00, 10, 2),
        (39, 3, 'EQU-CIN-DEP', 'Cinta Kinesiológica Tape Adhesiva Deportiva 5m', 8.00, 15.00, 15, 3),
        (40, 3, 'EQU-SIL-ARB', 'Silbato de Árbitro Fox 40 Sonido Profesional', 6.00, 12.00, 12, 2);

    -- Recorrer cada sede activa en el sistema
    FOR r_sede IN
        SELECT s.id_sede, s.nombre, coalesce(u.correo, 'dueno@canchero.pe') AS correo_dueno
        FROM public.sede s
        LEFT JOIN public.usuario u ON u.id_usuario = s.id_dueno
        WHERE s.estado = 'A'
    LOOP
        v_cod_prefix := 'S' || r_sede.id_sede || '-';

        -- Recorrer los 40 productos del catálogo
        FOR r_prod IN SELECT * FROM tmp_catalogo_40 ORDER BY item_no
        LOOP
            -- 1. Insertar o actualizar producto con código específico de sede
            INSERT INTO public.producto (
                id_categoria,
                codigo_barras,
                nombre,
                precio_compra,
                precio_venta,
                stock_minimo,
                estado,
                usucre,
                pccre,
                feccre
            ) VALUES (
                r_prod.id_categoria,
                v_cod_prefix || r_prod.codigo_base,
                r_prod.nombre,
                r_prod.precio_compra,
                r_prod.precio_venta,
                r_prod.stock_minimo,
                'A',
                'SEED_SCRIPT',
                'SQL_RUNNER',
                v_fecha
            )
            ON CONFLICT (codigo_barras) DO UPDATE
                SET precio_compra = EXCLUDED.precio_compra,
                    precio_venta  = EXCLUDED.precio_venta,
                    stock_minimo  = EXCLUDED.stock_minimo,
                    estado        = 'A'
            RETURNING id_producto INTO v_id_prod;

            -- 2. Asegurar que exista movimiento de saldo inicial en kardex para la sede
            IF NOT EXISTS (
                SELECT 1 FROM public.kardex
                WHERE id_sede = r_sede.id_sede
                  AND id_producto = v_id_prod
                  AND estado = 'A'
            ) THEN
                INSERT INTO public.kardex (
                    id_producto,
                    id_sede,
                    id_tipo_mov_inv,
                    cantidad,
                    precio_unitario,
                    saldo_stock,
                    motivo,
                    fecha,
                    estado,
                    usucre,
                    pccre,
                    feccre
                ) VALUES (
                    v_id_prod,
                    r_sede.id_sede,
                    1,
                    r_prod.stock_inicial,
                    r_prod.precio_compra,
                    r_prod.stock_inicial,
                    'Carga de catálogo inicial (40 productos) - Sede ' || r_sede.nombre,
                    v_fecha,
                    'A',
                    'SEED_SCRIPT',
                    'SQL_RUNNER',
                    v_fecha
                );
            END IF;
        END LOOP;

        RAISE NOTICE 'Cargados 40 productos con inventario Kardex para sede % (%)',
            r_sede.id_sede, r_sede.nombre;
    END LOOP;

END;
$seed_productos$;

COMMIT;

-- Comprobación resumida de productos e inventario cargados por sede
SELECT s.id_sede,
       s.nombre AS sede_nombre,
       count(DISTINCT p.id_producto) AS total_productos_activos,
       sum(k.saldo_stock) AS unidades_stock_total
FROM public.sede s
JOIN public.kardex k ON k.id_sede = s.id_sede AND k.estado = 'A'
JOIN public.producto p ON p.id_producto = k.id_producto AND p.estado = 'A'
WHERE s.estado = 'A'
GROUP BY s.id_sede, s.nombre
ORDER BY s.id_sede;
