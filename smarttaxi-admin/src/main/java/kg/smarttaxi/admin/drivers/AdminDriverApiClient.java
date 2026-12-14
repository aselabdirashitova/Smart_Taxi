package kg.smarttaxi.admin.drivers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminApiPaths;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

public class AdminDriverApiClient {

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

    public List<JsonNode> getDrivers() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + AdminApiPaths.DRIVERS))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken())
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        checkResponse(response);

        JsonNode json = mapper.readTree(response.body());

        if (!json.isArray()) {
            throw new IllegalStateException(
                    "Сервер вернул неверный формат списка водителей"
            );
        }

        return mapper.convertValue(
                json,
                mapper.getTypeFactory().constructCollectionType(
                        List.class,
                        JsonNode.class
                )
        );
    }

    public JsonNode createDriver(Map<String, Object> driverData)
            throws Exception {

        String body = mapper.writeValueAsString(driverData);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + AdminApiPaths.DRIVERS))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + AdminSession.getToken())
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        checkResponse(response);
        return mapper.readTree(response.body());
    }

    private void checkResponse(HttpResponse<String> response)
            throws Exception {

        if (response.statusCode() >= 200
                && response.statusCode() < 300) {
            return;
        }

        String message = "Ошибка сервера: HTTP "
                + response.statusCode();

        try {
            JsonNode json = mapper.readTree(response.body());

            if (json.hasNonNull("message")) {
                message = json.get("message").asText();
            } else if (json.hasNonNull("error")) {
                message = json.get("error").asText();
            }
        } catch (Exception ignored) {
        }

        throw new IllegalStateException(message);
    }
}
