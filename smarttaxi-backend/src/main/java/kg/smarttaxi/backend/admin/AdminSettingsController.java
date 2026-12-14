package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminSettingKey;
import kg.smarttaxi.common.admin.AdminSystemInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping(AdminApiPaths.SETTINGS)
public class AdminSettingsController {
    private final AdminSettingsService settings;

    public AdminSettingsController(AdminSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    public List<AdminSettingKey> listKeys() {
        return settings.listKeys();
    }

    @GetMapping("/system")
    public AdminSystemInfo systemInfo() {
        return settings.systemInfo();
    }
}
