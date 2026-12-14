package kg.smarttaxi.backend.routing;

import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.backend.map.RoadNetwork;
import kg.smarttaxi.backend.map.RoadNetworkProvider;
import kg.smarttaxi.common.geo.GeoUtils;
import kg.smarttaxi.common.routing.AStarPathFinder;
import kg.smarttaxi.common.routing.RoadNode;
import kg.smarttaxi.common.routing.RouteResult;
import kg.smarttaxi.backend.traffic.TrafficService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Optional;

@Service
public class RoutingService {

    private static final Logger log =
            LoggerFactory.getLogger(RoutingService.class);

    private final RoadNetworkProvider networkProvider;
    private final double maxSnapDistanceMeters;
    private final TrafficService trafficService;
    private final AStarPathFinder pathFinder = new AStarPathFinder();

    @Autowired
    public RoutingService(
            RoadNetworkProvider networkProvider,
            TrafficService trafficService,
            @Value("${smarttaxi.routing.max-snap-distance-meters:500}")
            double maxSnapDistanceMeters
    ) {
        this.networkProvider = networkProvider;
        this.trafficService = trafficService;
        this.maxSnapDistanceMeters = maxSnapDistanceMeters;
    }

    public RoutingService(RoadNetworkProvider networkProvider, double maxSnapDistanceMeters) {
        this(networkProvider, null, maxSnapDistanceMeters);
    }

    public RouteResponse buildRoute(
            double startLat,
            double startLon,
            double endLat,
            double endLon
    ) {

        if (!GeoUtils.isValidCoordinate(startLat, startLon)
                || !GeoUtils.isValidCoordinate(endLat, endLon)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Некорректные географические координаты."
            );
        }

        RoadNetwork net = networkProvider.getNetwork();

        // Привязка к дороге с проверкой расстояния. Раньше точка за
        // пределами загруженной области молча привязывалась к самому
        // близкому узлу, пусть даже в километрах от клика.
        RoadNode startNode = snap(net, startLat, startLon, "отправления");
        RoadNode endNode = snap(net, endLat, endLon, "назначения");

        Optional<RouteResult> result = trafficService == null
                ? pathFinder.findPath(net.graph(), startNode.id(), endNode.id())
                : pathFinder.findPath(net.graph(), startNode.id(), endNode.id(),
                        trafficService.costs(net.graph(), java.time.Instant.now()));

        if (result.isEmpty()) {
            throw new ApiException(
                    HttpStatus.NOT_FOUND,
                    "Маршрут между выбранными точками не найден."
            );
        }

        RouteResult route = result.get();

        log.debug("Маршрут: узлов={}, {} м, {} с",
                route.nodes().size(),
                Math.round(route.totalDistanceMeters()),
                Math.round(route.estimatedTimeSeconds()));

        return new RouteResponse(
                startNode.id(),
                endNode.id(),
                GeoUtils.distanceMeters(startLat, startLon,
                        startNode.latitude(), startNode.longitude()),
                GeoUtils.distanceMeters(endLat, endLon,
                        endNode.latitude(), endNode.longitude()),
                route.nodes(),
                route.totalDistanceMeters(),
                route.estimatedTimeSeconds()
        );
    }

    private RoadNode snap(
            RoadNetwork net, double lat, double lon, String what
    ) {
        return net.index()
                .findNearest(lat, lon, maxSnapDistanceMeters)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "Точка " + what + " дальше "
                                + Math.round(maxSnapDistanceMeters)
                                + " м от ближайшей дороги или за пределами "
                                + "загруженной области карты."
                ));
    }
}
