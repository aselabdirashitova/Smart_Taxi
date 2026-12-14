package kg.smarttaxi.backend.driver;

import kg.smarttaxi.backend.map.RoadNetwork;
import kg.smarttaxi.common.driver.Driver;
import kg.smarttaxi.common.driver.DriverStatus;
import kg.smarttaxi.common.geo.GeoUtils;
import kg.smarttaxi.common.routing.AStarPathFinder;
import kg.smarttaxi.common.routing.RoadNode;
import kg.smarttaxi.common.routing.RouteResult;
import kg.smarttaxi.backend.traffic.TrafficService;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Подбор водителя по времени проезда до клиента с учётом односторонних
 * дорог и скоростей. Ближайший по прямой не обязательно приедет быстрее:
 * через дорогу с односторонним движением ему может понадобиться объезд.
 */
@Service
public class DispatchService {

    // Сколько раз повторяем, если выбранного водителя успели занять
    private static final int MAX_ATTEMPTS = 3;

    private final DriverService driverService;
    private final AStarPathFinder pathFinder = new AStarPathFinder();
    private final TrafficService trafficService;
    @Autowired
    public DispatchService(DriverService driverService, TrafficService trafficService) {
        this.driverService = driverService;
        this.trafficService = trafficService;
    }

    public DispatchService(DriverService driverService) { this(driverService, null); }

    public Optional<DriverMatch> assignNearest(
            RoadNetwork network,
            long pickupNodeId
    ) {
        return assignNearest(network,pickupNodeId,null);
    }

    public Optional<DriverMatch> assignNearest(RoadNetwork network,long pickupNodeId,String vehicleClass) {
        return assignNearest(network, pickupNodeId, vehicleClass, null);
    }

    public Optional<DriverMatch> assignNearest(
            RoadNetwork network, long pickupNodeId, String vehicleClass, Double maxPickupMinutes) {

        RoadNode pickup = network.graph().getNode(pickupNodeId);

        if (pickup == null) {
            return Optional.empty();
        }

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {

            List<Driver> candidates = driverService.availableDrivers()
                    .stream()
                    .filter(d -> vehicleClass == null || driverService.suitsTariff(d.id(),vehicleClass))
                    .sorted(Comparator.comparingDouble(d ->
                            GeoUtils.distanceMeters(
                                    pickup.latitude(), pickup.longitude(),
                                    d.latitude(), d.longitude())))
                    .toList();

            if (candidates.isEmpty()) {
                return Optional.empty();
            }

            Driver bestDriver = null;
            RouteResult bestRoute = null;

            for (Driver driver : candidates) {

                Optional<RouteResult> route = trafficService == null
                        ? pathFinder.findPath(network.graph(), driver.nodeId(), pickupNodeId)
                        : pathFinder.findPath(network.graph(), driver.nodeId(), pickupNodeId,
                                trafficService.costs(network.graph(), java.time.Instant.now()));

                if (route.isPresent()
                        && (maxPickupMinutes == null
                        || route.get().estimatedTimeSeconds() <= maxPickupMinutes * 60.0)
                        && (bestRoute == null || route.get().estimatedTimeSeconds()
                        < bestRoute.estimatedTimeSeconds())) {

                    bestDriver = driver;
                    bestRoute = route.get();
                }
            }

            if (bestDriver == null) {
                return Optional.empty();
            }

            // Удерживаем блокировку до записи назначения в той же транзакции.
            if (driverService.reserve(bestDriver)) {
                return Optional.of(new DriverMatch(
                        bestDriver.withStatus(DriverStatus.OFFERED),
                        bestRoute.estimatedTimeSeconds(),
                        bestRoute.totalDistanceMeters(),
                        bestRoute.nodes()
                ));
            }

        }

        return Optional.empty();
    }
}
