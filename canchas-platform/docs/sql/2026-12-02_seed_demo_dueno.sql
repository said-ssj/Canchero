-- Datos de demostración para la cuenta dueno@canchero.pe (entrega final).
-- Crea: reservas futuras (itinerario) y pasadas completadas en sus sedes,
-- y para cada sede sin ventas: caja, turnos cerrados, ventas POS con su kardex.
-- Idempotente: todo lleva usucre = 'DEMO_SEED' y se borra antes de volver a crear.
-- Requiere que la sede ya tenga productos en kardex (ver 2026-11-29_seed_40_productos_sedes.sql).

begin;

-- 1. Limpieza de una corrida anterior (orden inverso a las FK).
delete from kardex where usucre = 'DEMO_SEED';
delete from venta_detalle where usucre = 'DEMO_SEED';
delete from venta where usucre = 'DEMO_SEED';
delete from movimiento_caja where usucre = 'DEMO_SEED';
delete from sesion_caja where usucre = 'DEMO_SEED';
delete from caja where usucre = 'DEMO_SEED';
delete from pago_reserva where usucre = 'DEMO_SEED';
delete from reserva where usucre = 'DEMO_SEED';

do $$
declare
  v_dueno uuid := (select id_usuario from usuario where lower(correo) = 'dueno@canchero.pe');
  v_sede record;
  v_cancha record;
  v_cli uuid[];
  v_cli_user uuid[];
  v_dia int;
  v_hora int;
  v_i int := 0;
  v_monto numeric;
  v_res int;
  v_caja int;
  v_sesion int;
  v_venta int;
  v_prod record;
  v_qty int;
  v_saldo int;
  v_total numeric;
  v_n int;
  v_k int;
begin
  if v_dueno is null then
    raise exception 'No existe la cuenta dueno@canchero.pe';
  end if;

  select array_agg(id_cliente order by feccre), array_agg(id_usuario order by feccre)
    into v_cli, v_cli_user
    from (select id_cliente, id_usuario, feccre from cliente
          where id_usuario is not null and estado = 'A' order by feccre limit 10) c;
  if coalesce(array_length(v_cli, 1), 0) = 0 then
    raise exception 'No hay clientes con usuario para asignar reservas';
  end if;

  for v_sede in select id_sede from sede where id_dueno = v_dueno and estado = 'A' loop
    -- 2. Reservas: hasta 4 canchas por sede, 7 días futuros (confirmadas) y 14 pasados (completadas).
    for v_cancha in select id_cancha from cancha where id_sede = v_sede.id_sede and estado = 'A'
                    order by id_cancha limit 4 loop
      for v_dia in -14..7 loop
        foreach v_hora in array array[17, 19, 21] loop
          v_i := v_i + 1;
          -- Ocupación ~60 %: no todas las horas se reservan.
          continue when (v_i * 7 + v_dia) % 5 in (0, 3);
          continue when v_dia = 0 and v_hora <= extract(hour from (now() at time zone 'America/Lima'));
          continue when exists (
            select 1 from reserva r
            where r.id_cancha = v_cancha.id_cancha
              and r.fecha_reserva = (now() at time zone 'America/Lima')::date + v_dia
              and r.hora_inicio < make_time(v_hora + 1, 0, 0)
              and r.hora_fin > make_time(v_hora, 0, 0));
          v_monto := case when v_hora >= 19 then 90 else 70 end;
          insert into reserva (id_cliente, id_usuario, id_cancha, id_estado_reserva, fecha_reserva,
                               hora_inicio, hora_fin, monto_total, adelanto, saldo, codigo_pase,
                               usucre, pccre, feccre, estado)
          values (v_cli[1 + v_i % array_length(v_cli, 1)], v_cli_user[1 + v_i % array_length(v_cli, 1)],
                  v_cancha.id_cancha,
                  case when v_dia < 0 then 4 else 2 end,
                  (now() at time zone 'America/Lima')::date + v_dia,
                  make_time(v_hora, 0, 0), make_time(v_hora + 1, 0, 0),
                  v_monto,
                  case when v_dia < 0 then v_monto else v_monto / 2 end,
                  case when v_dia < 0 then 0 else v_monto / 2 end,
                  '#DEMO-' || lpad(v_i::text, 5, '0'),
                  'DEMO_SEED', 'SQL', now() - make_interval(days => greatest(1, 15 + v_dia)), 'A')
          returning id_reserva into v_res;

          insert into pago_reserva (id_reserva, id_metodo_pago, monto, fecha_pago, es_adelanto,
                                    usucre, pccre, feccre, estado)
          values (v_res, 1 + v_i % 3, case when v_dia < 0 then v_monto else v_monto / 2 end,
                  now() - make_interval(days => greatest(1, 15 + v_dia)), v_dia >= 0,
                  'DEMO_SEED', 'SQL', now(), 'A');
        end loop;
      end loop;
    end loop;

    -- 3. Ventas POS solo en sedes que aún no tienen ninguna.
    continue when exists (
      select 1 from venta v join sesion_caja sc on sc.id_sesion_caja = v.id_sesion_caja
      join caja k on k.id_caja = sc.id_caja where k.id_sede = v_sede.id_sede);
    continue when not exists (select 1 from kardex where id_sede = v_sede.id_sede);

    select id_caja into v_caja from caja where id_sede = v_sede.id_sede and estado = 'A' limit 1;
    if v_caja is null then
      insert into caja (id_sede, nombre_identificador, usucre, pccre, feccre, estado)
      values (v_sede.id_sede, 'Caja principal', 'DEMO_SEED', 'SQL', now(), 'A')
      returning id_caja into v_caja;
    end if;

    v_n := 0;
    for v_dia in reverse 14..1 loop
      insert into sesion_caja (id_caja, id_usuario, fecha_apertura, monto_apertura, fecha_cierre,
                               monto_cierre, monto_sistema, diferencia, usucre, pccre, feccre, estado)
      values (v_caja, v_dueno,
              ((now() at time zone 'America/Lima')::date - v_dia) + time '15:00',
              100, ((now() at time zone 'America/Lima')::date - v_dia) + time '23:00',
              100, 100, 0, 'DEMO_SEED', 'SQL', now(), 'A')
      returning id_sesion_caja into v_sesion;

      v_total := 0;
      for v_k in 1..(4 + v_dia % 4) loop
        v_n := v_n + 1;
        insert into venta (id_cliente, id_usuario, id_sesion_caja, fecha_venta, subtotal, igv, total,
                           tipo_comprobante, numero_comprobante, usucre, pccre, feccre, estado)
        values (null, v_dueno, v_sesion,
                ((now() at time zone 'America/Lima')::date - v_dia) + time '16:00' + make_interval(mins => v_k * 37),
                0, 0, 0, 'Boleta', 'B900-' || lpad(v_n::text, 8, '0'), 'DEMO_SEED', 'SQL', now(), 'A')
        returning id_venta into v_venta;

        -- 1 a 3 productos con stock por venta.
        for v_prod in
          select p.id_producto, coalesce(p.precio_venta, 5) precio,
                 (select kx.saldo_stock from kardex kx where kx.id_producto = p.id_producto
                    and kx.id_sede = v_sede.id_sede order by kx.fecha desc, kx.id_kardex desc limit 1) saldo
          from producto p
          where p.id_producto in (select distinct id_producto from kardex where id_sede = v_sede.id_sede)
          order by md5(p.id_producto::text || v_n::text)
          limit 1 + v_n % 3
        loop
          v_qty := 1 + (v_n + v_prod.id_producto) % 3;
          continue when coalesce(v_prod.saldo, 0) < v_qty;
          v_saldo := v_prod.saldo - v_qty;
          insert into venta_detalle (id_venta, id_producto, cantidad, precio_unitario, subtotal,
                                     usucre, pccre, feccre, estado)
          values (v_venta, v_prod.id_producto, v_qty, v_prod.precio, v_qty * v_prod.precio,
                  'DEMO_SEED', 'SQL', now(), 'A');
          insert into kardex (id_producto, id_sede, id_tipo_mov_inv, fecha, cantidad, precio_unitario,
                              saldo_stock, motivo, usucre, pccre, feccre, estado)
          values (v_prod.id_producto, v_sede.id_sede, 2,
                  ((now() at time zone 'America/Lima')::date - v_dia) + time '16:00' + make_interval(mins => v_k * 37),
                  v_qty, v_prod.precio, v_saldo, 'Venta ' || 'B900-' || lpad(v_n::text, 8, '0'),
                  'DEMO_SEED', 'SQL', now(), 'A');
        end loop;

        update venta set total = s.t, subtotal = round(s.t / 1.18, 2), igv = s.t - round(s.t / 1.18, 2)
        from (select coalesce(sum(subtotal), 0) t from venta_detalle where id_venta = v_venta) s
        where id_venta = v_venta;
        delete from venta where id_venta = v_venta and total = 0;
        v_total := v_total + coalesce((select total from venta where id_venta = v_venta), 0);
      end loop;

      insert into movimiento_caja (id_sesion_caja, id_tipo_movimiento, monto, concepto, fecha_movimiento,
                                   usucre, pccre, feccre, estado)
      values (v_sesion, 3, v_total, 'Ventas POS del turno',
              ((now() at time zone 'America/Lima')::date - v_dia) + time '22:55', 'DEMO_SEED', 'SQL', now(), 'A');
      update sesion_caja set monto_sistema = 100 + v_total, monto_cierre = 100 + v_total
      where id_sesion_caja = v_sesion;
    end loop;
  end loop;
end $$;

-- 4. Visto bueno de demo (lo mismo que el botón "Verificar sede" del superadmin):
--    las sedes de dueno@canchero.pe y las 4 primeras sedes de prueba aparecen en "Sedes destacadas".
update sede set estado_verificacion = 'VERIFICADA', verificada_en = now(), usmod = 'DEMO_SEED', fecmod = now()
where estado = 'A' and estado_verificacion <> 'SUSPENDIDA'
  and (id_dueno = (select id_usuario from usuario where lower(correo) = 'dueno@canchero.pe')
       or id_sede in (select id_sede from sede where estado = 'A' order by id_sede limit 6));

-- Resumen de lo creado.
select 'reservas' tipo, count(*) from reserva where usucre = 'DEMO_SEED'
union all select 'futuras', count(*) from reserva where usucre = 'DEMO_SEED' and fecha_reserva >= current_date
union all select 'ventas', count(*) from venta where usucre = 'DEMO_SEED'
union all select 'kardex', count(*) from kardex where usucre = 'DEMO_SEED';

commit;
