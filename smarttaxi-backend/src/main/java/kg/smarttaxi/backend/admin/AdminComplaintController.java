package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminComplaintSummary;
import kg.smarttaxi.common.admin.AdminPageRequest;
import kg.smarttaxi.common.admin.AdminPageResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

@RestController
@RequestMapping(AdminApiPaths.COMPLAINTS)
public class AdminComplaintController {
    private final AdminComplaintService complaints;

    public AdminComplaintController(AdminComplaintService complaints) {
        this.complaints = complaints;
    }

    @GetMapping
    public AdminPageResponse<AdminComplaintSummary> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "25") Integer size
    ) {
        return complaints.list(new AdminPageRequest(search, status, from, to, page, size));
    }
}
