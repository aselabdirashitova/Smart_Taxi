package kg.smarttaxi.client.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import kg.smarttaxi.common.tariff.TariffDto;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public class TariffApiClient {

    public CompletableFuture<List<TariffDto>> getActiveTariffs() {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(ApiSupport.BASE_URL + "/api/tariffs"))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        return ApiSupport.HTTP.sendAsync(
                        request,
                        HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
                )
                .thenApply(response -> {
                    if (response.statusCode() != 200) {
                        throw new RuntimeException(
                                ApiSupport.errorMessage(
                                        response.statusCode(),
                                        response.body()
                                )
                        );
                    }

                    try {
                        TariffDto[] tariffs = ApiSupport.JSON.readValue(
                                response.body(),
                                TariffDto[].class
                        );
                        return Arrays.asList(tariffs);
                    } catch (JsonProcessingException e) {
                        throw new RuntimeException(
                                "Сервер вернул некорректный список тарифов",
                                e
                        );
                    }
                });
    }
}