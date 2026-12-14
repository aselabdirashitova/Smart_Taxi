package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminTariffSummary;
import kg.smarttaxi.common.admin.AdminTariffOptions;
import kg.smarttaxi.common.admin.AdminTariffRequest;
import kg.smarttaxi.common.admin.AdminTariffActiveRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping(AdminApiPaths.TARIFFS)
public class AdminTariffController {
    private final AdminTariffService tariffs;

    public AdminTariffController(AdminTariffService tariffs) {
        this.tariffs = tariffs;
    }

    @GetMapping
    public List<AdminTariffSummary> list() {
        return tariffs.list();
    }

    @GetMapping("/options")
    public AdminTariffOptions options() {
        return tariffs.options();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public AdminTariffSummary create(@RequestBody AdminTariffRequest request) {
        return tariffs.create(request);
    }

    @PutMapping("/{id}")
    public AdminTariffSummary update(@PathVariable long id, @RequestBody AdminTariffRequest request) {
        return tariffs.update(id, request);
    }

    @PatchMapping("/{id}/active")
    public AdminTariffSummary setActive(@PathVariable long id, @RequestBody AdminTariffActiveRequest request) {
        return tariffs.setActive(id, request.active());
    }
}
