package kg.smarttaxi.client.routing;

import kg.smarttaxi.map.TaxiMapCanvas;

import java.util.List;

/** Маршрут вместе с расстоянием и временем, посчитанными на сервере. */
public record RouteInfo(
        List<TaxiMapCanvas.MapPoint> points,
        double distanceMeters,
        double durationSeconds
) {
}
