package kg.smarttaxi.backend.admin;

import kg.smarttaxi.common.admin.AdminComplaintSummary;
import kg.smarttaxi.common.admin.AdminPageRequest;
import kg.smarttaxi.common.admin.AdminPageResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

@Service
public class AdminComplaintService {
    private final JdbcTemplate jdbc;

    public AdminComplaintService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AdminPageResponse<AdminComplaintSummary> list(AdminPageRequest request) {
        String status = request.status() == null ? "" : request.status().trim().toUpperCase();
        String search = request.search() == null ? "" : request.search().trim();
        String filter = (status.isEmpty() ? "" : " AND status = ?")
                + (search.isEmpty() ? "" : " AND (CAST(id AS text) ILIKE ? OR CAST(driver_id AS text) ILIKE ?)")
                + (request.from() == null ? "" : " AND created_at >= ?")
                + (request.to() == null ? "" : " AND created_at <= ?");
        List<Object> filterArgs = new ArrayList<>();
        if (!status.isEmpty()) filterArgs.add(status);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            filterArgs.add(pattern);
            filterArgs.add(pattern);
        }
        if (request.from() != null) filterArgs.add(Timestamp.from(request.from()));
        if (request.to() != null) filterArgs.add(Timestamp.from(request.to()));

        Long count = jdbc.queryForObject("SELECT count(*) FROM complaints WHERE true" + filter,
                Long.class, filterArgs.toArray());
        long total = count == null ? 0 : count;
        List<Object> args = new ArrayList<>(filterArgs);
        args.add(request.size());
        args.add((long) request.page() * request.size());
        List<AdminComplaintSummary> items = jdbc.query("""
                SELECT id, driver_id, status, created_at
                FROM complaints
                WHERE true
                """ + filter + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                (rs, row) -> {
                    Timestamp created = rs.getTimestamp("created_at");
                    return new AdminComplaintSummary(rs.getLong("id"), rs.getLong("driver_id"),
                            rs.getString("status"), created == null ? null : created.toLocalDateTime().toString());
                }, args.toArray());
        int pages = total == 0 ? 0 : (int) ((total + request.size() - 1) / request.size());
        return new AdminPageResponse<>(items, request.page(), request.size(), total, pages);
    }
}
