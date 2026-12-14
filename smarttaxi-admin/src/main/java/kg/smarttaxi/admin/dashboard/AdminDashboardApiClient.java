package kg.smarttaxi.admin.dashboard;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminDashboardSummary;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public class AdminDashboardApiClient {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final String baseUrl = System.getProperty(
            "smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080")
    );

    public AdminDashboardSummary getSummary() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + AdminApiPaths.DASHBOARD + "/summary"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken())
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String message = "Ошибка сервера: HTTP " + response.statusCode();
            try {
                JsonNode json = mapper.readTree(response.body());
                if (json.hasNonNull("message")) {
                    message = json.get("message").asText();
                }
            } catch (Exception ignored) {
            }
            throw new IllegalStateException(message);
        }
        return mapper.readValue(response.body(), AdminDashboardSummary.class);
    }
}
