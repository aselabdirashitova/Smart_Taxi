package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminPageRequest;
import kg.smarttaxi.common.admin.AdminPageResponse;
import kg.smarttaxi.common.admin.AdminPassengerSummary;
import kg.smarttaxi.common.admin.AdminOrderSummary;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping(AdminApiPaths.PASSENGERS)
public class AdminPassengerController {
    private final AdminPassengerService passengers;

    public AdminPassengerController(AdminPassengerService passengers) {
        this.passengers = passengers;
    }

    @GetMapping
    public AdminPageResponse<AdminPassengerSummary> list(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "25") Integer size
    ) {
        return passengers.list(new AdminPageRequest(search, null, null, null, page, size));
    }

    @GetMapping("/{id}")
    public AdminPassengerSummary get(@PathVariable long id) {
        return passengers.get(id);
    }

    @GetMapping("/{id}/orders")
    public List<AdminOrderSummary> recentOrders(
            @PathVariable long id,
            @RequestParam(defaultValue = "10") Integer size
    ) {
        passengers.get(id);
        return passengers.recentOrders(id, size == null ? 10 : size);
    }
}
