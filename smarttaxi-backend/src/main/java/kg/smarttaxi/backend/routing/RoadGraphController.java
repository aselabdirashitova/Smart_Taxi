package kg.smarttaxi.backend.routing;

import kg.smarttaxi.backend.map.GraphStatus;
import kg.smarttaxi.backend.map.OsmRoadGraphService;
import kg.smarttaxi.common.admin.AdminApiPaths;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RoadGraphController {

    private final OsmRoadGraphService osmRoadGraphService;

    private final RoutingService routingService;

    public RoadGraphController(
            OsmRoadGraphService osmRoadGraphService,
            RoutingService routingService
    ) {
        this.osmRoadGraphService = osmRoadGraphService;
        this.routingService = routingService;
    }

    // Состояние загрузки дорожного графа: NOT_STARTED/LOADING/READY/FAILED
    @GetMapping("/api/routing/status")
    public GraphStatus status() {
        return osmRoadGraphService.status();
    }

    // Запуск (или повтор) фоновой загрузки; сразу возвращает статус
    @PostMapping(AdminApiPaths.ROOT + "/routing/load")
    public GraphStatus loadRoadGraph() {
        osmRoadGraphService.startLoading();
        return osmRoadGraphService.status();
    }

    // Построение маршрута между двумя точками
    @GetMapping("/api/routing/route")
    public RouteResponse getRoute(
            @RequestParam("startLat") double startLat,
            @RequestParam("startLon") double startLon,
            @RequestParam("endLat") double endLat,
            @RequestParam("endLon") double endLon
    ) {
        return routingService.buildRoute(
                startLat, startLon, endLat, endLon
        );
    }
}
