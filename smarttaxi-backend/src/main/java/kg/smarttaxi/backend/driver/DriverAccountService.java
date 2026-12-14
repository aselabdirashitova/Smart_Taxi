package kg.smarttaxi.backend.driver;

import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.common.driver.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class DriverAccountService {
    private final JdbcTemplate db;
    private final boolean simulation;
    public DriverAccountService(JdbcTemplate db,
            @Value("${smarttaxi.simulation.enabled:false}") boolean simulation) {
        this.db = db;
        this.simulation = simulation;
    }

    public DriverProfile profile(long userId) {
        List<DriverProfile> rows = db.query("""
            SELECT dp.*, u.full_name, u.phone, v.brand, v.model, v.plate_number,
                   loc.latitude, loc.longitude,
                   (SELECT count(*) FROM trips t WHERE t.driver_id=dp.id
                     AND t.status='COMPLETED' AND t.completed_at >= CURRENT_DATE) AS trips_today,
                   (SELECT COALESCE(sum(t.driver_earnings),0) FROM trips t WHERE t.driver_id=dp.id
                     AND t.status='COMPLETED' AND t.completed_at >= CURRENT_DATE) AS earnings_today
            FROM driver_profiles dp JOIN users u ON u.id=dp.user_id
            LEFT JOIN LATERAL (SELECT brand,model,plate_number FROM vehicles
                WHERE driver_id=dp.id AND active ORDER BY id DESC LIMIT 1) v ON TRUE
            LEFT JOIN LATERAL (SELECT latitude,longitude FROM driver_locations
                WHERE driver_id=dp.id
                  AND ((?=true AND source='SIMULATION' AND simulation_run_id IN (SELECT id FROM simulation_runs WHERE status='RUNNING'))
                    OR (?=false AND COALESCE(source,'GPS') <> 'SIMULATION'))
                ORDER BY recorded_at DESC,id DESC LIMIT 1) loc ON TRUE
            WHERE u.id=? AND u.role='DRIVER'
            """, (rs,n) -> new DriverProfile(rs.getLong("id"), userId,
                    rs.getString("full_name"),rs.getString("phone"),rs.getString("brand"),
                    rs.getString("model"),rs.getString("plate_number"),
                    DriverStatus.valueOf(rs.getString("status")),rs.getBigDecimal("rating"),
                    rs.getInt("completed_orders"),rs.getInt("trips_today"),rs.getBigDecimal("earnings_today"),
                    nullableCoordinate(rs,"latitude"),nullableCoordinate(rs,"longitude"),simulation), simulation, simulation, userId);
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND,"Профиль водителя не найден");
        return rows.getFirst();
    }

    private static Double nullableCoordinate(java.sql.ResultSet rs,String column) throws java.sql.SQLException {
        java.math.BigDecimal value=rs.getBigDecimal(column);
        return value==null?null:value.doubleValue();
    }

    /** All commands serialize on the same driver row as dispatch reservation. */
    public long lock(long userId) {
        List<Long> ids = db.query("""
            SELECT dp.id FROM driver_profiles dp JOIN users u ON u.id=dp.user_id
            WHERE u.id=? AND u.role='DRIVER' FOR UPDATE OF dp
            """, (rs,n)->rs.getLong(1),userId);
        if(ids.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND,"Профиль водителя не найден");
        return ids.getFirst();
    }

    public void context(long userId,String reason) {
        db.queryForObject("SELECT set_config('smarttaxi.user_id', ?, true)",String.class,Long.toString(userId));
        db.queryForObject("SELECT set_config('smarttaxi.reason', ?, true)",String.class,reason);
    }

    @Transactional
    public DriverProfile shift(long userId, boolean online) {
        long id=lock(userId);
        DriverProfile p=profile(userId);
        if(p.status()==DriverStatus.SUSPENDED) throw new ApiException(HttpStatus.FORBIDDEN,"Водитель заблокирован");
        if(p.status()==DriverStatus.BUSY || p.status()==DriverStatus.OFFERED)
            throw new ApiException(HttpStatus.CONFLICT,"Сначала завершите назначенный заказ");
        if(online && (p.latitude()==null || p.plateNumber()==null))
            throw new ApiException(HttpStatus.CONFLICT,"Для выхода на линию нужны координаты и активный автомобиль");
        context(userId,online ? "Выход на линию" : "Завершение смены");
        db.update("UPDATE driver_profiles SET status=? WHERE id=?",online ? "AVAILABLE":"OFFLINE",id);
        return profile(userId);
    }

    @Transactional
    public void location(long userId,DriverLocationRequest location) {
        if(simulation) throw new ApiException(HttpStatus.CONFLICT,"Координатами управляет симуляция");
        location.validate();
        long id=lock(userId);
        if(profile(userId).status()==DriverStatus.SUSPENDED)
            throw new ApiException(HttpStatus.FORBIDDEN,"Водитель заблокирован");
        db.update("INSERT INTO driver_locations(driver_id,latitude,longitude,source) VALUES (?,?,?,?)",
                id,location.latitude(),location.longitude(),location.source());
    }
}
