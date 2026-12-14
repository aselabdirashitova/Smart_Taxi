package kg.smarttaxi.admin.analytics;

import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminAnalyticsSummary;
import kg.smarttaxi.common.admin.AdminApiPaths;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;

public class AdminAnalyticsApiClient {
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl = System.getProperty("smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080"));

    public AdminAnalyticsSummary summary(LocalDate from, LocalDate to) throws Exception {
        String path = AdminApiPaths.ANALYTICS + "/summary?from=" + from + "&to=" + to;
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(15))
                .header("Authorization", "Bearer " + AdminSession.getToken()).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("Ошибка загрузки аналитики: HTTP " + response.statusCode());
        }
        return mapper.readValue(response.body(), AdminAnalyticsSummary.class);
    }
}
