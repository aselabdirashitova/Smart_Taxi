

package kg.smarttaxi.client.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.ConnectException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;

/**
 * Общие настройки доступа к backend. Раньше адрес localhost:8080 и
 * HttpClient были скопированы в трёх классах.
 * Адрес можно переопределить: -Dsmarttaxi.api=http://host:8080
 * или переменной окружения SMARTTAXI_API.
 */
public final class ApiSupport {

    public static final String BASE_URL = resolveBaseUrl();

    public static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    public static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules();

    private ApiSupport() {
    }
public static HttpRequest.Builder authorizedRequest(String url) {

    HttpRequest.Builder builder = HttpRequest.newBuilder()
            .uri(URI.create(url));

    String token = kg.smarttaxi.client.auth.ClientSession.getToken();

    if (token != null && !token.isBlank()) {
        builder.header("Authorization", "Bearer " + token);
    }

    return builder;
}
    private static String resolveBaseUrl() {

        String value = System.getProperty("smarttaxi.api");

        if (value == null || value.isBlank()) {
            value = System.getenv("SMARTTAXI_API");
        }

        if (value == null || value.isBlank()) {
            value = "http://localhost:8080";
        }

        return value.endsWith("/")
                ? value.substring(0, value.length() - 1)
                : value;
    }

    /** Достаёт поле message из JSON-ответа backend. */
    public static String errorMessage(int status, String body) {

        try {
            JsonNode root = JSON.readTree(body);
            String message = root.path("message").asText("");

            if (!message.isBlank()) {
                return message;
            }
        } catch (Exception ignored) {
            // тело не JSON - используем текст по умолчанию
        }

        return "Ошибка сервера (HTTP " + status + ")";
    }

    /** Человекочитаемое сообщение для пользователя из любого исключения. */
    public static String userMessage(Throwable error) {

        Throwable cause = error;

        // Снимаем только обёртки CompletableFuture, не теряя
        // собственное сообщение исключения
        while ((cause instanceof CompletionException
                || cause instanceof ExecutionException)
                && cause.getCause() != null) {
            cause = cause.getCause();
        }

        if (cause instanceof HttpConnectTimeoutException
                || cause instanceof ConnectException) {
            return "Сервер недоступен. Проверьте, что backend запущен.";
        }

        if (cause instanceof HttpTimeoutException) {
            return "Сервер не ответил вовремя. Попробуйте ещё раз.";
        }

 
       String message = cause.getMessage();

        return (message == null || message.isBlank())
                ? cause.getClass().getSimpleName()
                : message;
    }
}
