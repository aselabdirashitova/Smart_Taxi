package kg.smarttaxi.client.routing;

import com.fasterxml.jackson.databind.JsonNode;
import kg.smarttaxi.client.api.ApiSupport;
import kg.smarttaxi.map.TaxiMapCanvas;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

public class RoutingApiClient {

    public CompletableFuture<RouteInfo> findRoute(
            double startLat,
            double startLon,
            double endLat,
            double endLon
    ) {

        String url = String.format(
                Locale.US,
                "%s/api/routing/route?startLat=%.8f&startLon=%.8f"
                        + "&endLat=%.8f&endLon=%.8f",
                ApiSupport.BASE_URL,
                startLat, startLon, endLat, endLon
        );

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(30))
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
                JsonNode root = ApiSupport.JSON.readTree(response.body());
                JsonNode nodes = root.path("nodes");

                if (!nodes.isArray() || nodes.isEmpty()) {
                    throw new IllegalStateException(
                            "Сервер вернул пустой маршрут."
                    );
                }

                List<TaxiMapCanvas.MapPoint> points = new ArrayList<>();

                // Точная начальная точка A (клик пользователя)
                points.add(new TaxiMapCanvas.MapPoint(startLat, startLon));

                // Дорожные узлы из A*
                for (JsonNode node : nodes) {
                    points.add(new TaxiMapCanvas.MapPoint(
                            node.path("latitude").asDouble(),
                            node.path("longitude").asDouble()
                    ));
                }

                // Точная конечная точка B
                points.add(new TaxiMapCanvas.MapPoint(endLat, endLon));

                return new RouteInfo(
                        List.copyOf(points),
                        root.path("totalDistanceMeters").asDouble(),
                        root.path("estimatedTimeSeconds").asDouble()
                );

            } catch (Exception e) {
                throw new RuntimeException(
                        "Не удалось обработать маршрут: " + e.getMessage(), e
                );
            }
        });
    }
}
