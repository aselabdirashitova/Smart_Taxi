package kg.smarttaxi.backend.driver;

import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.common.driver.DriverOrder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

/** PostgreSQL is the authority for assignment and state; no in-memory ownership. */
@Service
public class DriverOrderService {
    private final JdbcTemplate db;
    private final DriverAccountService accounts;
    private final boolean simulation;
    public DriverOrderService(JdbcTemplate db, DriverAccountService accounts,
            @Value("${smarttaxi.simulation.enabled:false}") boolean simulation) {
        this.db=db; this.accounts=accounts; this.simulation=simulation;
    }

    public DriverOrder current(long userId) {
        long driverId=accounts.profile(userId).id();
        List<Long> ids=db.query("""
            SELECT o.id FROM orders o JOIN dispatch_runs r ON r.order_id=o.id
            WHERE r.selected_driver_id=? AND r.status='DRIVER_SELECTED'
              AND o.status IN ('DRIVER_ASSIGNED','ACCEPTED','ARRIVED','IN_PROGRESS')
            ORDER BY o.id LIMIT 1
            """,(rs,n)->rs.getLong(1),driverId);
        return ids.isEmpty()? null : read(ids.getFirst());
    }

    public kg.smarttaxi.common.driver.Driver assignedDriver(long orderId) {
        var rows=db.query("""
            SELECT dp.id,u.full_name,dp.status,v.brand,v.model,v.plate_number,loc.latitude,loc.longitude
            FROM dispatch_runs r JOIN driver_profiles dp ON dp.id=r.selected_driver_id
            JOIN users u ON u.id=dp.user_id
            LEFT JOIN LATERAL (SELECT brand,model,plate_number FROM vehicles WHERE driver_id=dp.id AND active ORDER BY id DESC LIMIT 1) v ON TRUE
            LEFT JOIN LATERAL (SELECT latitude,longitude FROM driver_locations WHERE driver_id=dp.id
                AND ((?=true AND source='SIMULATION' AND simulation_run_id IN (SELECT id FROM simulation_runs WHERE status='RUNNING'))
                  OR (?=false AND COALESCE(source,'GPS') <> 'SIMULATION'))
                ORDER BY recorded_at DESC,id DESC LIMIT 1) loc ON TRUE
            WHERE r.order_id=? AND r.status='DRIVER_SELECTED' ORDER BY r.run_number DESC LIMIT 1
            """,(rs,n)->new kg.smarttaxi.common.driver.Driver(rs.getLong("id"),rs.getString("full_name"),
                    String.join(" ",java.util.Objects.toString(rs.getString("brand"),""),java.util.Objects.toString(rs.getString("model"),"")),
                    rs.getString("plate_number"),0,rs.getDouble("latitude"),rs.getDouble("longitude"),
                    kg.smarttaxi.common.driver.DriverStatus.valueOf(rs.getString("status"))),simulation,simulation,orderId);
        return rows.isEmpty()?null:rows.getFirst();
    }

    public DriverOrder read(long id) {
        return db.queryForObject("""
            SELECT o.*,u.full_name,u.phone FROM orders o JOIN users u ON u.id=o.passenger_id WHERE o.id=?
            """,(rs,n)->new DriverOrder(rs.getLong("id"),rs.getString("status"),
                    rs.getString("full_name"),rs.getString("phone"),rs.getString("pickup_address"),
                    rs.getString("destination_address"),rs.getDouble("pickup_latitude"),rs.getDouble("pickup_longitude"),
                    rs.getDouble("destination_latitude"),rs.getDouble("destination_longitude"),
                    rs.getBigDecimal("estimated_distance_km"),rs.getInt("estimated_duration_minutes"),
                    rs.getBigDecimal("estimated_fare")),id);
    }

    /** Called inside order creation transaction, after A* has selected and locked a driver. */
    public void assigned(long orderId, DriverMatch match) {
        db.update("""
            INSERT INTO dispatch_runs(order_id,run_number,algorithm,status,selected_driver_id,finished_at,selection_reason)
            VALUES (?,1,'NEAREST_DRIVER','DRIVER_SELECTED',?,CURRENT_TIMESTAMP,?)
            """,orderId,match.driver().id(),"Минимальное время подачи по дорожному графу A*");
    }

    @Transactional
    public DriverOrder action(long userId,long orderId,String action) {
        if(simulation) throw new ApiException(HttpStatus.CONFLICT,"Включён режим симуляции: этапами управляет сервер");
        // Lock order first, then profile: matches passenger cancellation and trip triggers.
        List<String> statuses=db.query("SELECT status FROM orders WHERE id=? FOR UPDATE",(rs,n)->rs.getString(1),orderId);
        if(statuses.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND,"Заказ не найден");
        long driverId=accounts.lock(userId);
        Boolean owned=db.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM dispatch_runs WHERE order_id=?
              AND selected_driver_id=? AND status='DRIVER_SELECTED')
            """,Boolean.class,orderId,driverId);
        if(!Boolean.TRUE.equals(owned)) throw new ApiException(HttpStatus.NOT_FOUND,"Заказ не найден");
        String target=target(action);
        String status=statuses.getFirst();
        if(status.equals(target)) return read(orderId); // retry after a lost response
        requireTransition(status,action);
        accounts.context(userId,"Действие водителя: "+action);
        advance(orderId,driverId,target);
        return read(orderId);
    }

    public static String target(String action) {
        return switch(action) {
            case "accept" -> "ACCEPTED";
            case "arrive" -> "ARRIVED";
            case "start" -> "IN_PROGRESS";
            case "complete" -> "COMPLETED";
            default -> throw new ApiException(HttpStatus.BAD_REQUEST,"Неизвестное действие");
        };
    }
    public static void requireTransition(String status,String action) {
        String expected=switch(action) {
            case "accept" -> "DRIVER_ASSIGNED";
            case "arrive" -> "ACCEPTED";
            case "start" -> "ARRIVED";
            case "complete" -> "IN_PROGRESS";
            default -> throw new ApiException(HttpStatus.BAD_REQUEST,"Неизвестное действие");
        };
        if(!expected.equals(status)) throw new ApiException(HttpStatus.CONFLICT,"Этап заказа изменился. Обновите данные");
    }

    /** Used by both manual commands and simulation, within a transaction holding the order lock. */
    public void advance(long orderId,long driverId,String target) {
        db.update("UPDATE orders SET status=? WHERE id=?",target,orderId);
        int changed;
        if("ACCEPTED".equals(target)) {
            changed=db.update("""
                INSERT INTO trips(order_id,driver_id,vehicle_id,status)
                SELECT ?,?,v.id,'CREATED' FROM vehicles v WHERE v.driver_id=? AND v.active
                ORDER BY v.id DESC LIMIT 1
                """,orderId,driverId,driverId);
        } else if("IN_PROGRESS".equals(target)) {
            changed=db.update("UPDATE trips SET status='IN_PROGRESS',started_at=CURRENT_TIMESTAMP WHERE order_id=? AND driver_id=? AND status='CREATED'",
                    orderId,driverId);
        } else if("COMPLETED".equals(target)) {
            changed=db.update("""
                UPDATE trips t SET status='COMPLETED',completed_at=CURRENT_TIMESTAMP,
                    actual_duration_minutes=GREATEST(0,CEIL(EXTRACT(EPOCH FROM (CURRENT_TIMESTAMP-t.started_at))/60))::integer,
                    final_fare=o.estimated_fare,
                    commission_amount=ROUND(o.estimated_fare*tf.commission_rate,2),
                    driver_earnings=o.estimated_fare-ROUND(o.estimated_fare*tf.commission_rate,2)
                FROM orders o JOIN tariffs tf ON tf.id=o.tariff_id
                WHERE t.order_id=o.id AND o.id=? AND t.driver_id=? AND t.status='IN_PROGRESS'
                """,orderId,driverId);
        } else {
            return;
        }
        if(changed!=1) throw new ApiException(HttpStatus.CONFLICT,
                "Связанная поездка или активный автомобиль не найдены. Обратитесь к администратору");
    }
}
