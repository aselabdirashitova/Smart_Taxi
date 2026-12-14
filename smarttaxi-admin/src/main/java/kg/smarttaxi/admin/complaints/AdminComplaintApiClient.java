package kg.smarttaxi.admin.complaints;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminComplaintSummary;
import kg.smarttaxi.common.admin.AdminPageResponse;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public class AdminComplaintApiClient {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl = System.getProperty("smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080"));

    public AdminPageResponse<AdminComplaintSummary> list(String search, String status, int page, int size)
            throws Exception {
        StringBuilder path = new StringBuilder(AdminApiPaths.COMPLAINTS).append("?page=").append(page)
                .append("&size=").append(size);
        if (search != null && !search.isBlank()) path.append("&search=")
                .append(URLEncoder.encode(search.trim(), StandardCharsets.UTF_8));
        if (status != null && !status.isBlank()) path.append("&status=")
                .append(URLEncoder.encode(status, StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken()).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Ошибка загрузки жалоб: HTTP " + response.statusCode());
        }
        JavaType type = mapper.getTypeFactory().constructParametricType(
                AdminPageResponse.class, AdminComplaintSummary.class);
        return mapper.readValue(response.body(), type);
    }
}
