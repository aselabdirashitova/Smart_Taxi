package kg.smarttaxi.backend.geo;

import kg.smarttaxi.common.geo.AddressCatalogEntry;
import kg.smarttaxi.backend.error.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class AddressCatalogService {
    private static final String ATTRIBUTION = "© OpenStreetMap contributors";
    private final JdbcTemplate jdbc;

    public AddressCatalogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<AddressCatalogEntry> search(String query) {
        if (query == null || query.trim().length() < 2 || query.length() > 120) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Введите не менее двух символов для поиска адреса");
        }
        String normalized = query.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        String prefix = escapeLike(normalized) + "%";
        String contains = "%" + escapeLike(normalized) + "%";
        return jdbc.query("""
                SELECT id, osm_type, osm_id, display_name, street, house_number,
                       locality, object_name, latitude, longitude
                FROM public.address_catalog
                WHERE lower(display_name) LIKE ? ESCAPE '\\'
                   OR lower(street) LIKE ? ESCAPE '\\'
                   OR lower(object_name) LIKE ? ESCAPE '\\'
                   OR lower(display_name) LIKE ? ESCAPE '\\'
                ORDER BY CASE WHEN lower(display_name) LIKE ? ESCAPE '\\' THEN 0 ELSE 1 END,
                         display_name
                LIMIT 25
                """, (rs, row) -> new AddressCatalogEntry(
                rs.getLong("id"), rs.getString("osm_type"), rs.getLong("osm_id"),
                rs.getString("display_name"), rs.getString("street"),
                rs.getString("house_number"), rs.getString("locality"),
                rs.getString("object_name"), rs.getDouble("latitude"),
                rs.getDouble("longitude"), ATTRIBUTION),
                prefix, prefix, prefix, contains, prefix);
    }

    public AddressCatalogEntry get(long id) {
        return jdbc.queryForObject("""
                SELECT id, osm_type, osm_id, display_name, street, house_number,
                       locality, object_name, latitude, longitude
                FROM public.address_catalog WHERE id = ?
                """, (rs, row) -> new AddressCatalogEntry(
                rs.getLong("id"), rs.getString("osm_type"), rs.getLong("osm_id"),
                rs.getString("display_name"), rs.getString("street"),
                rs.getString("house_number"), rs.getString("locality"),
                rs.getString("object_name"), rs.getDouble("latitude"),
                rs.getDouble("longitude"), ATTRIBUTION), id);
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
