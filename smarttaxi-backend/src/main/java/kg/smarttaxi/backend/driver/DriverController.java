package kg.smarttaxi.backend.driver;

import kg.smarttaxi.common.driver.DriverMapMarker;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class DriverController {

    private final DriverService driverService;

    public DriverController(DriverService driverService) {
        this.driverService = driverService;
    }

    // Пока дорожный граф грузится, вернёт 503 (водители ставятся на дороги)
    @GetMapping("/api/drivers")
    public List<DriverMapMarker> getDrivers() {
        return driverService.getMapMarkers();
    }
}
