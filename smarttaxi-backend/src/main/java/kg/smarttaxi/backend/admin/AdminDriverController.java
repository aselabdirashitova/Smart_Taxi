package kg.smarttaxi.backend.admin;

import kg.smarttaxi.backend.admin.dto.AdminDriverRequest;
import kg.smarttaxi.backend.admin.dto.AdminDriverResponse;
import kg.smarttaxi.common.admin.AdminApiPaths;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(AdminApiPaths.DRIVERS)
public class AdminDriverController {

    private final AdminDriverService adminDriverService;

    public AdminDriverController(AdminDriverService adminDriverService) {
        this.adminDriverService = adminDriverService;
    }

    @GetMapping
    public List<AdminDriverResponse> getDrivers() {
        return adminDriverService.getDrivers();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminDriverResponse createDriver(
            @RequestBody AdminDriverRequest request
    ) {
        return adminDriverService.createDriver(request);
    }
}
