package kg.smarttaxi.backend.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(name = "tariffs", schema = "public")
public class Tariff {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "tariffs_generator")
    @SequenceGenerator(
            name = "tariffs_generator",
            sequenceName = "tariffs_id_seq",
            allocationSize = 1
    )
    private Long id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "vehicle_class", nullable = false)
    private String vehicleClass;

    @Column(name = "base_fare", nullable = false)
    private BigDecimal baseFare;

    @Column(name = "price_per_km", nullable = false)
    private BigDecimal pricePerKm;

    @Column(name = "price_per_minute", nullable = false)
    private BigDecimal pricePerMinute;

    @Column(name = "minimum_fare", nullable = false)
    private BigDecimal minimumFare;

    @Column(name = "commission_rate", nullable = false)
    private BigDecimal commissionRate;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "active", nullable = false)
    private Boolean active;

    @Column(name = "valid_from", nullable = false)
    private LocalDateTime validFrom;

    @Column(name = "valid_until")
    private LocalDateTime validUntil;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "code", nullable = false)
    private String code;

    @Column(name = "dispatch_mode", nullable = false)
    private String dispatchMode;

    @Column(name = "max_pickup_minutes")
    private BigDecimal maxPickupMinutes;

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public String getVehicleClass() {
        return vehicleClass;
    }

    public BigDecimal getBaseFare() {
        return baseFare;
    }

    public BigDecimal getPricePerKm() {
        return pricePerKm;
    }

    public BigDecimal getPricePerMinute() {
        return pricePerMinute;
    }

    public BigDecimal getMinimumFare() {
        return minimumFare;
    }

    public BigDecimal getCommissionRate() {
        return commissionRate;
    }

    public String getCurrency() {
        return currency;
    }

    public Boolean getActive() {
        return active;
    }

    public LocalDateTime getValidFrom() {
        return validFrom;
    }

    public LocalDateTime getValidUntil() {
        return validUntil;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public String getCode() {
        return code;
    }

    public String getDispatchMode() {
        return dispatchMode;
    }

    public BigDecimal getMaxPickupMinutes() {
        return maxPickupMinutes;
    }

    public void setId(Long id) { this.id = id; }
    public void setName(String name) { this.name = name; }
    public void setDescription(String description) { this.description = description; }
    public void setCode(String code) { this.code = code; }
    public void setVehicleClass(String vehicleClass) { this.vehicleClass = vehicleClass; }
    public void setBaseFare(BigDecimal baseFare) { this.baseFare = baseFare; }
    public void setPricePerKm(BigDecimal pricePerKm) { this.pricePerKm = pricePerKm; }
    public void setPricePerMinute(BigDecimal pricePerMinute) { this.pricePerMinute = pricePerMinute; }
    public void setMinimumFare(BigDecimal minimumFare) { this.minimumFare = minimumFare; }
    public void setCommissionRate(BigDecimal commissionRate) { this.commissionRate = commissionRate; }
    public void setCurrency(String currency) { this.currency = currency; }
    public void setActive(Boolean active) { this.active = active; }
    public void setValidFrom(LocalDateTime validFrom) { this.validFrom = validFrom; }
    public void setValidUntil(LocalDateTime validUntil) { this.validUntil = validUntil; }
    public void setDispatchMode(String dispatchMode) { this.dispatchMode = dispatchMode; }
    public void setMaxPickupMinutes(BigDecimal maxPickupMinutes) { this.maxPickupMinutes = maxPickupMinutes; }
}
