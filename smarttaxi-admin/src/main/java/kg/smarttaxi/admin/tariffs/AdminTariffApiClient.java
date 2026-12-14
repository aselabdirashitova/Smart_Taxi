package kg.smarttaxi.admin.tariffs;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminTariffSummary;
import kg.smarttaxi.common.admin.AdminTariffRequest;
import kg.smarttaxi.common.admin.AdminTariffOptions;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Duration;
import java.util.List;

public class AdminTariffApiClient {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl = System.getProperty("smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080"));

    public List<AdminTariffSummary> list() throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + AdminApiPaths.TARIFFS))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken()).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Ошибка загрузки тарифов: HTTP " + response.statusCode());
        }
        return mapper.readValue(response.body(), new TypeReference<>() { });
    }

    public AdminTariffOptions options() throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + AdminApiPaths.TARIFFS + "/options"))
                .timeout(Duration.ofSeconds(15)).header("Authorization", "Bearer " + AdminSession.getToken())
                .GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        ensureSuccess(response);
        return mapper.readValue(response.body(), AdminTariffOptions.class);
    }

    public AdminTariffSummary create(AdminTariffRequest form) throws Exception {
        return send("POST", AdminApiPaths.TARIFFS, mapper.writeValueAsString(form));
    }

    public AdminTariffSummary update(long id, AdminTariffRequest form) throws Exception {
        return send("PUT", AdminApiPaths.TARIFFS + "/" + id, mapper.writeValueAsString(form));
    }

    public AdminTariffSummary setActive(long id, boolean active) throws Exception {
        return send("PATCH", AdminApiPaths.TARIFFS + "/" + id + "/active",
                mapper.writeValueAsString(java.util.Map.of("active", active)));
    }

    private AdminTariffSummary send(String method, String path, String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(20)).header("Authorization", "Bearer " + AdminSession.getToken())
                .header("Content-Type", "application/json")
                .method(method, BodyPublishers.ofString(body)).build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        ensureSuccess(response);
        return mapper.readValue(response.body(), AdminTariffSummary.class);
    }

    private void ensureSuccess(HttpResponse<String> response) {
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String message = "Ошибка тарифа: HTTP " + response.statusCode();
            try {
                String detail = mapper.readTree(response.body()).path("message").asText();
                if (!detail.isBlank()) message = detail;
            } catch (Exception ignored) { }
            throw new IllegalStateException(message);
        }
    }
}
