package pe.canchero.backend.service;

import java.math.BigDecimal;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import pe.canchero.backend.web.dto.AuthUserDto;

/** Agregados de plataforma, sin identidad de jugadores ni operaciones de escritura. */
@Service
public class GlobalDashboardService {
    public record Platform(long usuariosActivos,long usuariosInactivos,long duenosActivos,
        long sedesActivas,long sedesInactivas,long canchasActivas,long canchasInactivas) {}
    public record Period(long reservas,long confirmadas,long pendientes,long canceladas,long completadas,
        long registrosPago,BigDecimal cobrosRegistrados) {}
    public record Day(LocalDate fecha,long reservas,BigDecimal cobros) {}
    public record Venue(int id,String nombre,long reservas,long pendientes,BigDecimal cobros) {}
    public record Attention(Long revisionesPendientes,Long pagosEnRevision,Long retencionesVencidas) {}
    public record Dashboard(LocalDate desde,LocalDate hasta,OffsetDateTime actualizadoEn,Platform plataforma,
        Period periodo,Attention atencion,List<Day> actividad,List<Venue> sedes) {}
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private static final ZoneId LIMA=ZoneId.of("America/Lima");
    // Un registro por bloque no es un segundo cobro del proveedor. Nunca sumar tambien mp_pago.
    private static final String PAID="p.estado='A' and coalesce(lower(p.estado_liquidacion),'') not in ('reembolsado','contracargo','anulado','rechazado')";
    @org.springframework.beans.factory.annotation.Autowired
    public GlobalDashboardService(JdbcTemplate jdbc){this(jdbc,Clock.systemUTC());}
    GlobalDashboardService(JdbcTemplate jdbc,Clock clock){this.jdbc=jdbc;this.clock=clock;}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ,timeout=20)
    public Dashboard read(AuthUserDto user,LocalDate requestedFrom,LocalDate requestedTo){
        if(user==null)throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Inicia sesion");
        if(!Roles.isSuperAdmin(user.rol()))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"Resumen exclusivo del superadministrador");
        LocalDate to=requestedTo==null?LocalDate.now(clock.withZone(LIMA)):requestedTo;
        LocalDate from=requestedFrom==null?to.minusDays(29):requestedFrom;
        if(from.isAfter(to) || ChronoUnit.DAYS.between(from,to)>365 || from.getYear()<2000 || to.getYear()>2100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Elige un periodo valido de hasta 366 dias");
        LocalDateTime start=from.atStartOfDay(),end=to.plusDays(1).atStartOfDay();
        var people=jdbc.queryForMap("""
            select count(*) filter(where u.estado='A') as activos,
              count(*) filter(where u.estado is distinct from 'A') as inactivos,
              count(*) filter(where u.estado='A' and lower(r.nombre) in ('dueno','dueño','owner','propietario')) as duenos
            from usuario u left join rol r on r.id_rol=u.id_rol
            """);
        var venues=jdbc.queryForMap("select count(*) filter(where estado='A') activos,count(*) filter(where estado is distinct from 'A') inactivos from sede");
        var courts=jdbc.queryForMap("select count(*) filter(where c.estado='A' and s.estado='A') activos,count(*) filter(where c.estado is distinct from 'A' or s.estado is distinct from 'A') inactivos from cancha c join sede s on s.id_sede=c.id_sede");
        Platform platform=new Platform(n(people,"activos"),n(people,"inactivos"),n(people,"duenos"),n(venues,"activos"),n(venues,"inactivos"),n(courts,"activos"),n(courts,"inactivos"));
        var reservations=jdbc.queryForMap("""
            select count(*) total,
              count(*) filter(where r.estado='A' and lower(er.nombre) like 'confirm%') confirmadas,
              count(*) filter(where r.estado='A' and lower(er.nombre) like 'pend%') pendientes,
              count(*) filter(where r.estado is distinct from 'A' or lower(er.nombre) like 'cancel%') canceladas,
              count(*) filter(where r.estado='A' and lower(er.nombre) like 'complet%') completadas
            from reserva r left join estado_reserva er on er.id_estado_reserva=r.id_estado_reserva
            where r.fecha_reserva>=? and r.fecha_reserva<=?
            """,from,to);
        var payments=jdbc.queryForMap("select count(*) total,coalesce(sum(p.monto),0) monto from pago_reserva p where "+PAID+" and p.fecha_pago>=? and p.fecha_pago<?",start,end);
        Period period=new Period(n(reservations,"total"),n(reservations,"confirmadas"),n(reservations,"pendientes"),n(reservations,"canceladas"),n(reservations,"completadas"),n(payments,"total"),(BigDecimal)payments.get("monto"));
        List<Day> days=jdbc.query("""
            with dias as (select generate_series(cast(? as date),cast(? as date),interval '1 day')::date fecha),
            reservas as (select fecha_reserva fecha,count(*) total from reserva where fecha_reserva>=? and fecha_reserva<=? group by fecha_reserva),
            pagos as (select p.fecha_pago::date fecha,sum(p.monto) monto from pago_reserva p where
            """+PAID+"""
              and p.fecha_pago>=? and p.fecha_pago<? group by p.fecha_pago::date)
            select d.fecha,coalesce(r.total,0),coalesce(p.monto,0) from dias d
            left join reservas r on r.fecha=d.fecha left join pagos p on p.fecha=d.fecha order by d.fecha
            """,(r,i)->new Day(r.getObject(1,LocalDate.class),r.getLong(2),r.getBigDecimal(3)),from,to,from,to,start,end);
        List<Venue> top=jdbc.query("""
            with reservas as (
              select c.id_sede,count(*) total,count(*) filter(where r.estado='A' and lower(er.nombre) like 'pend%') pendientes
              from reserva r join cancha c on c.id_cancha=r.id_cancha left join estado_reserva er on er.id_estado_reserva=r.id_estado_reserva
              where r.fecha_reserva>=? and r.fecha_reserva<=? group by c.id_sede),
            pagos as (select c.id_sede,sum(p.monto) monto from pago_reserva p join reserva r on r.id_reserva=p.id_reserva
              join cancha c on c.id_cancha=r.id_cancha where
            """+PAID+"""
              and p.fecha_pago>=? and p.fecha_pago<? group by c.id_sede)
            select s.id_sede,s.nombre,coalesce(r.total,0),coalesce(r.pendientes,0),coalesce(p.monto,0)
            from sede s left join reservas r on r.id_sede=s.id_sede left join pagos p on p.id_sede=s.id_sede
            where coalesce(r.total,0)>0 or coalesce(p.monto,0)<>0
            order by coalesce(r.total,0) desc,coalesce(p.monto,0) desc,s.id_sede limit 8
            """,(r,i)->new Venue(r.getInt(1),r.getString(2),r.getLong(3),r.getLong(4),r.getBigDecimal(5)),from,to,start,end);
        Long reviews=exists("chat_revision")?jdbc.queryForObject("select count(*) from chat_revision where estado='pendiente'",Long.class):null;
        boolean mp=exists("mp_checkout");
        String roots=mp && Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from information_schema.columns where table_schema='public' and table_name='mp_checkout' and column_name='id_checkout_padre')",Boolean.class))?" and id_checkout_padre is null":"";
        Attention attention=new Attention(reviews,
            mp?jdbc.queryForObject("select count(*) from mp_checkout where estado='revision'"+roots,Long.class):null,
            mp?jdbc.queryForObject("select count(*) from mp_checkout where estado='pendiente' and vence_en<=?"+roots,Long.class,OffsetDateTime.now(clock)):null);
        return new Dashboard(from,to,OffsetDateTime.now(clock),platform,period,attention,days,top);
    }
    private boolean exists(String table){return Boolean.TRUE.equals(jdbc.queryForObject("select to_regclass(?) is not null",Boolean.class,"public."+table));}
    private static long n(java.util.Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
}
