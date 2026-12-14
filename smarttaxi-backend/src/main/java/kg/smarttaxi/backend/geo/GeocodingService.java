package kg.smarttaxi.backend.geo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.common.geo.GeocodedAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Low-volume OSM Nominatim adapter. Lookups are cached and serialized to stay
 * within the public service's one-request-per-second policy.
 */
@Service
public class GeocodingService {
    private static final String ATTRIBUTION = "© OpenStreetMap contributors";
    private static final long MIN_REQUEST_INTERVAL_MS = 1_100;
    private static final ConcurrentHashMap<String, GeocodedAddress> CACHE = new ConcurrentHashMap<>();
    private static long lastRequestStartedAt;

    private final String endpoint;
    private final String userAgent;
    private final ObjectMapper mapper = new ObjectMapper();
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    public GeocodingService(
            @Value("${smarttaxi.geocoding.endpoint:https://nominatim.openstreetmap.org}") String endpoint,
            @Value("${smarttaxi.geocoding.user-agent:SmartTaxi/1.0 (educational taxi dispatch project)}") String userAgent) {
        this.endpoint = endpoint.replaceAll("/+$", "");
        this.userAgent = userAgent;
    }

    public GeocodedAddress reverse(double latitude, double longitude) {
        validateCoordinates(latitude, longitude);
        String key = String.format(Locale.ROOT, "reverse:%.5f:%.5f", latitude, longitude);
        return cached(key, () -> lookup("/reverse?format=jsonv2&zoom=18&lat="
                + latitude + "&lon=" + longitude + "&accept-language=ru"));
    }

    public GeocodedAddress search(String query) {
        if (query == null || query.isBlank() || query.trim().length() < 4 || query.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Укажите адрес длиной от 4 до 200 символов");
        }
        String normalized = query.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
        String key = "search:" + normalized;
        return cached(key, () -> lookup("/search?format=jsonv2&limit=1&countrycodes=kg&addressdetails=1&accept-language=ru&q="
                + URLEncoder.encode(query.trim(), StandardCharsets.UTF_8)));
    }

    private GeocodedAddress cached(String key, Supplier<GeocodedAddress> lookup) {
        GeocodedAddress present = CACHE.get(key);
        if (present != null) return present;
        GeocodedAddress resolved = CACHE.computeIfAbsent(key, ignored -> lookup.get());
        if (CACHE.size() > 5_000) {
            CACHE.keySet().stream().limit(CACHE.size() - 4_000).forEach(CACHE::remove);
        }
        return resolved;
    }

    private GeocodedAddress lookup(String path) {
        try {
            waitForRateLimit();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint + path))
                    .timeout(Duration.ofSeconds(12))
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .GET().build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Сервис адресов временно недоступен");
            }
            JsonNode root = mapper.readTree(response.body());
            JsonNode result = root.isArray() ? (root.isEmpty() ? null : root.get(0)) : root;
            if (result == null || !result.hasNonNull("display_name")
                    || !result.hasNonNull("lat") || !result.hasNonNull("lon")) {
                throw new ApiException(HttpStatus.NOT_FOUND, "Адрес для указанной точки не найден");
            }
            double latitude = Double.parseDouble(result.get("lat").asText());
            double longitude = Double.parseDouble(result.get("lon").asText());
            validateCoordinates(latitude, longitude);
            return new GeocodedAddress(result.get("display_name").asText(), latitude, longitude, ATTRIBUTION);
        } catch (ApiException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Запрос адреса прерван");
        } catch (Exception e) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Не удалось получить адрес; проверьте соединение с геокодером");
        }
    }

    private static synchronized void waitForRateLimit() {
        long now = System.currentTimeMillis();
        long wait = MIN_REQUEST_INTERVAL_MS - (now - lastRequestStartedAt);
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Запрос адреса прерван");
            }
        }
        lastRequestStartedAt = System.currentTimeMillis();
    }

    private static void validateCoordinates(double latitude, double longitude) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                || latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Некорректные координаты");
        }
    }
}
