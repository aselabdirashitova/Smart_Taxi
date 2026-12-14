
package kg.smarttaxi.client.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import kg.smarttaxi.common.order.OrderHistoryItem;
import java.util.List;
import kg.smarttaxi.common.order.CreateOrderRequest;
import kg.smarttaxi.common.order.OrderTracking;
import kg.smarttaxi.common.order.TaxiOrder;


import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public class OrderApiClient {

    /** Сервер сам строит маршрут, считает цену и подбирает водителя. */
    public CompletableFuture<TaxiOrder> createOrder(
            double pickupLat,
            double pickupLon,
            double destinationLat,
            double destinationLon
    ) {
        return createOrder(
                pickupLat, pickupLon,
                destinationLat, destinationLon,
                "ECONOMY"
        );
    }

    public CompletableFuture<TaxiOrder> createOrder(
            double pickupLat,
            double pickupLon,
            double destinationLat,
            double destinationLon,
            String tariffCode
    ) {
        return createOrder(pickupLat, pickupLon, destinationLat, destinationLon,
                tariffCode, null, null);
    }

    public CompletableFuture<TaxiOrder> createOrder(
            double pickupLat,
            double pickupLon,
            double destinationLat,
            double destinationLon,
            String tariffCode,
            String pickupAddress,
            String destinationAddress
    ) {

        String json;

        try {
            json = ApiSupport.JSON.writeValueAsString(
                    new CreateOrderRequest(
                            pickupLat, pickupLon,
                            destinationLat, destinationLon,
                            tariffCode,
                            pickupAddress,
                            destinationAddress
                    )
            );
        } catch (JsonProcessingException e) {
            return CompletableFuture.failedFuture(e);
        }

        HttpRequest request = ApiSupport.authorizedRequest(
                        ApiSupport.BASE_URL + "/api/orders"
                )
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        json, StandardCharsets.UTF_8
                ))
                .build();

        return send(request, TaxiOrder.class);
    }


    /** История заказов текущего пассажира. */
    public CompletableFuture<List<OrderHistoryItem>> getHistory() {
        HttpRequest request = ApiSupport.authorizedRequest(
                        ApiSupport.BASE_URL + "/api/orders/history"
                )
                .timeout(Duration.ofSeconds(15))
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
                        new TypeReference<List<OrderHistoryItem>>() {}
                );
            } catch (JsonProcessingException e) {
                throw new RuntimeException(
                        "Не удалось прочитать историю заказов: " + e.getOriginalMessage(), e
                );
            }
        });
    }

    public CompletableFuture<TaxiOrder> cancelOrder(long orderId) {

        HttpRequest request = ApiSupport.authorizedRequest(
                        ApiSupport.BASE_URL + "/api/orders/" + orderId + "/cancel"
                )
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.noBody())
                .build();

        return send(request, TaxiOrder.class);
    }

    /** Статус заказа и время до конца текущего этапа. */
    public CompletableFuture<OrderTracking> getTracking(long orderId) {

        HttpRequest request = ApiSupport.authorizedRequest(
                        ApiSupport.BASE_URL + "/api/orders/" + orderId + "/tracking"
                )
                .timeout(Duration.ofSeconds(5))
                .GET()
                .build();
        return send(request, OrderTracking.class);
    }

    private <T> CompletableFuture<T> send(
            HttpRequest request,
            Class<T> type
    ) {

        return ApiSupport.HTTP.sendAsync(
                request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)
        ).thenApply(response -> {

            if (response.statusCode() != 200
                    && response.statusCode() != 201) {
                throw new RuntimeException(ApiSupport.errorMessage(
                        response.statusCode(), response.body()
                ));
            }

            try {
                return ApiSupport.JSON.readValue(response.body(), type);
            } catch (JsonProcessingException e) {
                throw new RuntimeException(
                        "Сервер вернул некорректный ответ", e
                );
            }
        });
    }
}
