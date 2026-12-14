package kg.smarttaxi.admin.orders;

import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminOrderDetails;
import kg.smarttaxi.common.admin.AdminOrderSummary;
import kg.smarttaxi.common.admin.AdminPageResponse;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

public class AdminOrderApiClient {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl = System.getProperty("smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080"));

    public AdminPageResponse<AdminOrderSummary> list(
            String search, String status, int page, int size) throws Exception {
        StringBuilder query = new StringBuilder("?page=").append(page).append("&size=").append(size);
        if (search != null && !search.isBlank()) {
            query.append("&search=").append(URLEncoder.encode(search.trim(), StandardCharsets.UTF_8));
        }
        if (status != null && !status.isBlank()) {
            query.append("&status=").append(URLEncoder.encode(status, StandardCharsets.UTF_8));
        }
        HttpResponse<String> response = send(AdminApiPaths.ORDERS + query);
        JavaType type = mapper.getTypeFactory().constructParametricType(
                AdminPageResponse.class, AdminOrderSummary.class);
        return mapper.readValue(response.body(), type);
    }

    public AdminOrderDetails get(long id) throws Exception {
        HttpResponse<String> response = send(AdminApiPaths.ORDERS + "/" + id);
        return mapper.readValue(response.body(), AdminOrderDetails.class);
    }

    private HttpResponse<String> send(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken())
                .GET().build();
        HttpResponse<String> response = client.send(request,
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String message = "Ошибка сервера: HTTP " + response.statusCode();
            try {
                var json = mapper.readTree(response.body());
                if (json.hasNonNull("message")) message = json.get("message").asText();
            } catch (Exception ignored) { }
            throw new IllegalStateException(message);
        }
        return response;
    }
}
