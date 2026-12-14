package kg.smarttaxi.backend.fare;

import kg.smarttaxi.backend.entity.Tariff;
import kg.smarttaxi.backend.repository.TariffRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import kg.smarttaxi.backend.error.ApiException;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class TariffService {

    private final TariffRepository tariffRepository;

    public TariffService(TariffRepository tariffRepository) {
        this.tariffRepository = tariffRepository;
    }

    public List<Tariff> getActiveTariffs() {
        return tariffRepository.findByActiveTrue();
    }

    public Tariff getActiveTariffByCode(String code) {
        return tariffRepository.findByCodeAndActiveTrue(
                code.trim().toUpperCase()
        ).orElseThrow(() -> new ApiException(
                HttpStatus.NOT_FOUND,
                "Активный тариф не найден: " + code
        ));
    }

    public List<Tariff> getActiveTariffsByVehicleClass(String vehicleClass) {
        return tariffRepository.findByVehicleClassAndActiveTrue(
                vehicleClass.trim().toUpperCase()
        );
    }
}
