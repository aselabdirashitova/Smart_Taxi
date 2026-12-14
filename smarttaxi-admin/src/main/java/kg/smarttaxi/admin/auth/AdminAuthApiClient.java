package kg.smarttaxi.admin.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

public class AdminAuthApiClient {

    private final ObjectMapper mapper = new ObjectMapper();

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final String baseUrl = System.getProperty(
            "smarttaxi.api",
            System.getenv().getOrDefault(
                    "SMARTTAXI_API",
                    "http://localhost:8080"
            )
    );

    public void login(String phone, String password) throws Exception {

        String requestBody = mapper.writeValueAsString(
                Map.of(
                        "phone", phone,
                        "password", password
                )
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/api/auth/login"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        JsonNode json = mapper.readTree(response.body());

        if (response.statusCode() != 200) {
            String message = json.hasNonNull("message")
                    ? json.get("message").asText()
                    : "Ошибка входа";

            throw new IllegalArgumentException(message);
        }

        String role = json.path("role").asText("");

        if (!"ADMIN".equalsIgnoreCase(role)) {
            throw new IllegalArgumentException(
                    "Доступ запрещён. Эта учётная запись не является администратором."
            );
        }

        AdminSession.start(
                json.path("id").asLong(),
                json.path("fullName").asText(),
                json.path("phone").asText(),
                json.path("token").asText(),
                role
        );
    }
}
