package kg.smarttaxi.admin.dispatcher;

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

public class AdminDispatcherApiClient {

    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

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
                .uri(URI.create(baseUrl + AdminApiPaths.DISPATCHER))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken())
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(
                request,
                HttpResponse.BodyHandlers.ofString()
        );

        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException(
                    "Ошибка загрузки диспетчерской: HTTP " + response.statusCode()
            );
        }

        JsonNode json = mapper.readTree(response.body());

        if (!json.isArray()) {
            throw new IllegalStateException(
                    "Сервер вернул неверный формат диспетчерской"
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
}
