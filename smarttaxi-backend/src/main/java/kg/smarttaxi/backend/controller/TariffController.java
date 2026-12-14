
package kg.smarttaxi.backend.controller;

import kg.smarttaxi.backend.entity.Tariff;
import kg.smarttaxi.backend.fare.TariffService;
import kg.smarttaxi.common.tariff.TariffDto;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/tariffs")
public class TariffController {

    private final TariffService tariffService;

    public TariffController(TariffService tariffService) {
        this.tariffService = tariffService;
    }

    @GetMapping
    public List<TariffDto> getActiveTariffs() {
        return tariffService.getActiveTariffs()
                .stream()
                .map(this::toDto)
                .toList();
    }

    @GetMapping("/{code}")
    public TariffDto getActiveTariff(@PathVariable String code) {
        return toDto(tariffService.getActiveTariffByCode(code));
    }

    private TariffDto toDto(Tariff tariff) {
        return new TariffDto(
                tariff.getId(),
                tariff.getName(),
                tariff.getCode(),
                tariff.getVehicleClass(),
                tariff.getMinimumFare(),
                tariff.getCurrency().trim()
        );
    }
}
