package kg.smarttaxi.client.auth;

import kg.smarttaxi.client.api.ApiSupport;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public class AuthApiClient {

    public CompletableFuture<LoginResponse> login(
            String phone,
            String password
    ) {
        try {
            LoginRequest body = new LoginRequest(phone, password);

            String json = ApiSupport.JSON.writeValueAsString(body);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ApiSupport.BASE_URL + "/api/auth/login"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            json, StandardCharsets.UTF_8
                    ))
                    .build();

            return ApiSupport.HTTP.sendAsync(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            ).thenApply(response -> {

                if (response.statusCode() != 200) {
                    throw new RuntimeException(ApiSupport.errorMessage(
                            response.statusCode(), response.body()
                    ));
                }

                try {
                    LoginResponse result = ApiSupport.JSON.readValue(
                            response.body(), LoginResponse.class
                    );

                    ClientSession.start(
                            result.token(),
                            result.id(),
                            result.fullName(),
                            result.phone(),
                            result.role()
                    );

                    return result;

                } catch (Exception e) {
                    throw new RuntimeException(
                            "Не удалось обработать ответ авторизации", e
                    );
                }
            });

        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }
    public CompletableFuture<String> register(
            String fullName,
            String phone,
            String email,
            String password
    ) {
        try {
            var body = java.util.Map.of(
                    "fullName", fullName.trim(),
                    "phone", phone.trim(),
                    "email", email == null ? "" : email.trim(),
                    "password", password,
                    "role", "PASSENGER"
            );

            String json = ApiSupport.JSON.writeValueAsString(body);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ApiSupport.BASE_URL + "/api/auth/register"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            json, StandardCharsets.UTF_8
                    ))
                    .build();

            return ApiSupport.HTTP.sendAsync(
                    request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
            ).thenApply(response -> {
                if (response.statusCode() != 201) {
                    throw new RuntimeException(ApiSupport.errorMessage(
                            response.statusCode(), response.body()
                    ));
                }

                try {
                    var result = ApiSupport.JSON.readTree(response.body());
                    return result.path("message").asText(
                            "Регистрация прошла успешно"
                    );
                } catch (Exception e) {
                    throw new RuntimeException(
                            "Не удалось обработать ответ регистрации", e
                    );
                }
            });

        } catch (Exception e) {
            return CompletableFuture.failedFuture(e);
        }
    }

    public void logout() {
        ClientSession.clear();
    }
}
