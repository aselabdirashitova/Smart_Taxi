package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminDispatcherDriver;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping(AdminApiPaths.DISPATCHER)
public class AdminDispatcherController {

    private final AdminDispatcherService dispatcherService;

    public AdminDispatcherController(AdminDispatcherService dispatcherService) {
        this.dispatcherService = dispatcherService;
    }

    @GetMapping
    public List<AdminDispatcherDriver> getDrivers() {
        return dispatcherService.getDrivers();
    }
}
