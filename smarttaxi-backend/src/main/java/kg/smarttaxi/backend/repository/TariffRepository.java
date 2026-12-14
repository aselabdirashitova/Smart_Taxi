package kg.smarttaxi.backend.repository;

import kg.smarttaxi.backend.entity.Tariff;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TariffRepository extends JpaRepository<Tariff, Long> {

    // Все активные тарифы
    List<Tariff> findByActiveTrue();

    // Активный тариф по коду: ECONOMY, COMFORT, BUSINESS и т.д.
    Optional<Tariff> findByCodeAndActiveTrue(String code);

    // Активные тарифы определённого класса автомобиля
    List<Tariff> findByVehicleClassAndActiveTrue(String vehicleClass);
}
