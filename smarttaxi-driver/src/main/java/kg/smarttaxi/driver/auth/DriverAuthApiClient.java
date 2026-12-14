package kg.smarttaxi.driver.auth;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public class DriverAuthApiClient {

    private static final String BASE_URL =
            System.getProperty(
                    "smarttaxi.api",
                    System.getenv().getOrDefault(
                            "SMARTTAXI_API",
                            "http://localhost:8080"
                    )
            ).replaceAll("/+$", "");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private static final ObjectMapper JSON =
            new ObjectMapper().findAndRegisterModules();

    public CompletableFuture<LoginResponse> login(
            String phone,
            String password
    ) {
        try {
            LoginRequest body = new LoginRequest(
                    phone.trim(),
                    password
            );

            String json = JSON.writeValueAsString(body);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(BASE_URL + "/api/auth/login"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            json,
                            StandardCharsets.UTF_8
                    ))
                    .build();

            return HTTP.sendAsync(
                    request,
                    HttpResponse.BodyHandlers.ofString(
                            StandardCharsets.UTF_8
                    )
            ).thenApply(response -> {

                if (response.statusCode() != 200) {
                    String message="Ошибка входа: HTTP "+response.statusCode();
                    try { message=JSON.readTree(response.body()).path("message").asText(message); }
                    catch(Exception ignored) { }
                    throw new RuntimeException(message);
                }

                try {
                    LoginResponse result = JSON.readValue(
                            response.body(),
                            LoginResponse.class
                    );

                    if (!"DRIVER".equalsIgnoreCase(result.role())) {
                        throw new RuntimeException(
                                "Этот аккаунт не является аккаунтом водителя"
                        );
                    }

                    return result;

                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new RuntimeException(
                            "Не удалось обработать ответ сервера",
                            e
                    );
                }
            });

        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    public void logout() {
        DriverSession.clear();
    }

    public record LoginRequest(
            String phone,
            String password
    ) {
    }

    public record LoginResponse(
            long id,
            String fullName,
            String phone,
            String role,
            String token,
            String message
    ) {
    }
}
