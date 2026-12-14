package kg.smarttaxi.backend.admin;

import kg.smarttaxi.backend.entity.Tariff;
import kg.smarttaxi.backend.repository.TariffRepository;
import kg.smarttaxi.common.admin.AdminTariffSummary;
import kg.smarttaxi.common.admin.AdminTariffOptions;
import kg.smarttaxi.common.admin.AdminTariffRequest;
import kg.smarttaxi.backend.error.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class AdminTariffService {
    private final TariffRepository tariffs;
    private final JdbcTemplate jdbc;

    public AdminTariffService(TariffRepository tariffs, JdbcTemplate jdbc) {
        this.tariffs = tariffs;
        this.jdbc = jdbc;
    }

    public List<AdminTariffSummary> list() {
        return tariffs.findAll(Sort.by(Sort.Order.asc("code"), Sort.Order.desc("validFrom")))
                .stream().map(this::toSummary).toList();
    }

    public AdminTariffOptions options() {
        return new AdminTariffOptions(distinct("vehicle_class"),
                distinct("dispatch_mode"), distinct("currency"));
    }

    @Transactional
    public AdminTariffSummary create(AdminTariffRequest request) {
        validate(request);
        if (jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM tariffs WHERE code=? AND active AND valid_until IS NULL)",
                Boolean.class, cleanCode(request.code()))) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Для этого кода уже существует активная версия тарифа");
        }
        long id = insertVersion(request, cleanCode(request.code()), LocalDateTime.now());
        return tariffs.findById(id).map(this::toSummary).orElseThrow();
    }

    @Transactional
    public AdminTariffSummary update(long id, AdminTariffRequest request) {
        validate(request);
        Tariff current = jdbc.query("SELECT * FROM tariffs WHERE id=? FOR UPDATE",
                rs -> rs.next() ? mapTariff(rs) : null, id);
        if (current == null) throw new ApiException(HttpStatus.NOT_FOUND, "Тариф не найден");

        String oldCode = current.getCode().trim();
        String requestedCode = cleanCode(request.code());
        boolean used = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM orders WHERE tariff_id=?)", Boolean.class, id);
        if (used && !oldCode.equals(requestedCode)) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Код тарифа с историческими заказами менять нельзя");
        }

        if (!used) {
            jdbc.update("""
                    UPDATE tariffs SET name=?, description=?, code=?, vehicle_class=?, base_fare=?,
                        price_per_km=?, price_per_minute=?, minimum_fare=?, commission_rate=?,
                        currency=?, active=?, dispatch_mode=?, max_pickup_minutes=?
                    WHERE id=?
                    """, clean(request.name()), blankToNull(request.description()), requestedCode,
                    request.vehicleClass().trim(), request.baseFare(), request.pricePerKm(),
                    request.pricePerMinute(), request.minimumFare(), request.commissionRate(),
                    request.currency().trim().toUpperCase(), request.active(),
                    request.dispatchMode().trim(), request.maxPickupMinutes(), id);
            return tariffs.findById(id).map(this::toSummary).orElseThrow();
        }

        if (current.getValidUntil() != null) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Историческую версию нельзя редактировать; выберите текущую версию тарифа");
        }
        boolean otherCurrentActive = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM tariffs WHERE code=? AND id<>?
                    AND active AND valid_until IS NULL)
                """, Boolean.class, oldCode, id);
        if (otherCurrentActive) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "У тарифа уже есть другая активная текущая версия");
        }
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("UPDATE tariffs SET active=false, valid_until=? WHERE id=?", now, id);
        long newId = insertVersion(request, oldCode, now);
        return tariffs.findById(newId).map(this::toSummary).orElseThrow();
    }

    @Transactional
    public AdminTariffSummary setActive(long id, boolean active) {
        Tariff tariff = jdbc.query("SELECT * FROM tariffs WHERE id=? FOR UPDATE",
                rs -> rs.next() ? mapTariff(rs) : null, id);
        if (tariff == null) throw new ApiException(HttpStatus.NOT_FOUND, "Тариф не найден");
        if (active && tariff.getValidUntil() != null) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Историческую версию нельзя активировать; создайте новую версию");
        }
        jdbc.update("UPDATE tariffs SET active=? WHERE id=?", active, id);
        return tariffs.findById(id).map(this::toSummary).orElseThrow();
    }

    private long insertVersion(AdminTariffRequest request, String code, LocalDateTime validFrom) {
        try {
            return jdbc.queryForObject("""
                    INSERT INTO tariffs (name, description, code, vehicle_class, base_fare,
                        price_per_km, price_per_minute, minimum_fare, commission_rate,
                        currency, active, valid_from, valid_until, created_at, dispatch_mode,
                        max_pickup_minutes)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, CURRENT_TIMESTAMP, ?, ?)
                    RETURNING id
                    """, Long.class, clean(request.name()), blankToNull(request.description()), code,
                    request.vehicleClass().trim(), request.baseFare(), request.pricePerKm(),
                    request.pricePerMinute(), request.minimumFare(), request.commissionRate(),
                    request.currency().trim().toUpperCase(), request.active(), validFrom,
                    request.dispatchMode().trim(), request.maxPickupMinutes());
        } catch (DataIntegrityViolationException conflict) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Тариф не прошёл ограничения базы данных; проверьте код, класс и значения параметров");
        }
    }

    private void validate(AdminTariffRequest r) {
        if (r == null || r.name() == null || r.name().isBlank() || r.code() == null
                || r.code().isBlank() || r.vehicleClass() == null || r.dispatchMode() == null
                || r.currency() == null || r.baseFare() == null || r.pricePerKm() == null
                || r.pricePerMinute() == null || r.minimumFare() == null || r.commissionRate() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Заполните все обязательные поля тарифа");
        }
        if (r.name().length() > 160 || r.description() != null && r.description().length() > 2000
                || !cleanCode(r.code()).matches("[A-Z0-9_-]{2,40}")
                || r.currency().trim().length() != 3) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Проверьте название, код, описание и валюту");
        }
        if (r.baseFare().signum() < 0 || r.pricePerKm().signum() < 0
                || r.pricePerMinute().signum() < 0 || r.minimumFare().signum() <= 0
                || r.commissionRate().signum() < 0
                || r.commissionRate().compareTo(BigDecimal.ONE) > 0
                || r.maxPickupMinutes() != null && r.maxPickupMinutes().signum() <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Цены не могут быть отрицательными; минимум и время подачи должны быть больше нуля; комиссия — от 0 до 1");
        }
        if (!options().vehicleClasses().contains(r.vehicleClass().trim())
                || !options().dispatchModes().contains(r.dispatchMode().trim())
                || !options().currencies().contains(r.currency().trim())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Выберите класс, режим диспетчеризации и валюту из существующих значений базы");
        }
    }

    private List<String> distinct(String column) {
        // The identifiers are fixed constants, never request parameters.
        return jdbc.query("SELECT DISTINCT " + column + " FROM tariffs WHERE " + column
                        + " IS NOT NULL ORDER BY 1",
                (rs, row) -> rs.getString(1).trim());
    }

    private Tariff mapTariff(java.sql.ResultSet rs) throws java.sql.SQLException {
        Tariff t = new Tariff();
        t.setId(rs.getLong("id")); t.setName(rs.getString("name"));
        t.setDescription(rs.getString("description")); t.setCode(rs.getString("code"));
        t.setVehicleClass(rs.getString("vehicle_class")); t.setBaseFare(rs.getBigDecimal("base_fare"));
        t.setPricePerKm(rs.getBigDecimal("price_per_km")); t.setPricePerMinute(rs.getBigDecimal("price_per_minute"));
        t.setMinimumFare(rs.getBigDecimal("minimum_fare")); t.setCommissionRate(rs.getBigDecimal("commission_rate"));
        t.setCurrency(rs.getString("currency")); t.setActive(rs.getBoolean("active"));
        t.setValidFrom(rs.getTimestamp("valid_from").toLocalDateTime());
        java.sql.Timestamp until = rs.getTimestamp("valid_until");
        t.setValidUntil(until == null ? null : until.toLocalDateTime());
        t.setDispatchMode(rs.getString("dispatch_mode"));
        t.setMaxPickupMinutes(rs.getBigDecimal("max_pickup_minutes"));
        return t;
    }

    private static String clean(String value) { return value.trim(); }
    private static String blankToNull(String value) { return value == null || value.isBlank() ? null : value.trim(); }
    private static String cleanCode(String value) { return value == null ? "" : value.trim().toUpperCase(); }

    private AdminTariffSummary toSummary(Tariff tariff) {
        return new AdminTariffSummary(
                tariff.getId(), tariff.getName(), tariff.getDescription(), tariff.getCode(),
                tariff.getVehicleClass(), tariff.getBaseFare(), tariff.getPricePerKm(),
                tariff.getPricePerMinute(), tariff.getMinimumFare(), tariff.getCommissionRate(),
                tariff.getCurrency().trim(), Boolean.TRUE.equals(tariff.getActive()),
                tariff.getValidFrom() == null ? null : tariff.getValidFrom().toString(),
                tariff.getValidUntil() == null ? null : tariff.getValidUntil().toString(),
                tariff.getDispatchMode(), tariff.getMaxPickupMinutes(),
                jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM orders WHERE tariff_id=?)",
                        Boolean.class, tariff.getId())
        );
    }
}
