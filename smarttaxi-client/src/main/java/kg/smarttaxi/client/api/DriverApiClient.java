package kg.smarttaxi.client.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import kg.smarttaxi.common.driver.DriverMapMarker;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class DriverApiClient {

    public CompletableFuture<List<DriverMapMarker>> fetchDrivers() {

HttpRequest request = ApiSupport.authorizedRequest(
        ApiSupport.BASE_URL + "/api/drivers"
)
        .timeout(Duration.ofSeconds(10))
        .GET()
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
                return ApiSupport.JSON.readValue(
                        response.body(),
                        new TypeReference<List<DriverMapMarker>>() {}
                );
            } catch (JsonProcessingException e) {
                throw new RuntimeException(
                        "Сервер вернул некорректный список водителей", e
                );
            }
        });
    }
}
