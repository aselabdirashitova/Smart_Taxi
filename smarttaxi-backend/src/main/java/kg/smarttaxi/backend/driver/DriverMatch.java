package kg.smarttaxi.backend.driver;

import kg.smarttaxi.common.driver.Driver;
import kg.smarttaxi.common.routing.RoadNode;

import java.util.List;

/**
 * Подобранный водитель: сам водитель (выбранный для предложения заказа), время и длина его
 * пути до клиента и узлы этого пути (по ним водитель потом "едет").
 */
public record DriverMatch(
        Driver driver,
        double etaSeconds,
        double distanceMeters,
        List<RoadNode> route
) {
}