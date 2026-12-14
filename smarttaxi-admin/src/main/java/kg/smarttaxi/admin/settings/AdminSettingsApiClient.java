package kg.smarttaxi.admin.settings;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.admin.AdminSettingKey;
import kg.smarttaxi.common.admin.AdminSystemInfo;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

public class AdminSettingsApiClient {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl = System.getProperty("smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080"));

    public List<AdminSettingKey> listKeys() throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + AdminApiPaths.SETTINGS))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken()).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Ошибка загрузки настроек: HTTP " + response.statusCode());
        }
        return mapper.readValue(response.body(), new TypeReference<>() { });
    }

    public AdminSystemInfo systemInfo() throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + AdminApiPaths.SETTINGS + "/system"))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken()).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Ошибка состояния системы: HTTP " + response.statusCode());
        }
        return mapper.readValue(response.body(), AdminSystemInfo.class);
    }
}
