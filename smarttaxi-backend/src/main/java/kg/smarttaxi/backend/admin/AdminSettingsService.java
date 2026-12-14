package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminSettingKey;
import kg.smarttaxi.common.admin.AdminSystemInfo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;

@Service
public class AdminSettingsService {
    private final JdbcTemplate jdbc;
    private final String version;

    public AdminSettingsService(JdbcTemplate jdbc,
            @Value("${info.app.version:1.0-SNAPSHOT}") String version) {
        this.jdbc = jdbc;
        this.version = version;
    }

    /** Return setting identifiers only; values may contain sensitive configuration. */
    public List<AdminSettingKey> listKeys() {
        return jdbc.query("SELECT key FROM system_settings ORDER BY key",
                (rs, row) -> new AdminSettingKey(rs.getString("key")));
    }

    public AdminSystemInfo systemInfo() {
        String database;
        try {
            jdbc.queryForObject("SELECT 1", Integer.class);
            database = "Подключена";
        } catch (Exception ignored) {
            database = "Недоступна";
        }
        return new AdminSystemInfo("Работает", database, version);
    }
}
