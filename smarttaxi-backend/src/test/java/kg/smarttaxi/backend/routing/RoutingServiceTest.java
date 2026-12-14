package kg.smarttaxi.backend.routing;

import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.backend.map.RoadNetwork;
import kg.smarttaxi.common.routing.NodeSpatialIndex;
import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RoutingServiceTest {

    private final RoutingService service = new RoutingService(() -> {
        RoadGraph g = new RoadGraph();
        g.addNode(new RoadNode(1, 42.870, 74.560));
        g.addNode(new RoadNode(2, 42.871, 74.560));
        g.addNode(new RoadNode(3, 42.871, 74.562));
        g.addBidirectionalEdge(new RoadEdge(1, 2, 111, 50, "primary"));
        g.addBidirectionalEdge(new RoadEdge(2, 3, 164, 50, "primary"));
        return new RoadNetwork(g, new NodeSpatialIndex(g.getAllNodes()));
    }, 500);

    @Test
    void buildsRouteBetweenNearbyPoints() {
        RouteResponse r = service.buildRoute(
                42.8701, 74.5601, 42.8711, 74.5621);

        assertEquals(1, r.startNodeId());
        assertEquals(3, r.endNodeId());
        assertEquals(3, r.nodes().size());
        assertEquals(275, r.totalDistanceMeters(), 1e-9);
    }

    @Test
    void rejectsPointFarFromAnyRoad() {
        // ~5 км от единственных дорог
        ApiException e = assertThrows(ApiException.class, () ->
                service.buildRoute(42.9150, 74.560, 42.871, 74.562));
        assertEquals(422, e.getStatus().value());
        assertTrue(e.getMessage().contains("отправления"));
    }

    @Test
    void rejectsFarDestinationWithOwnMessage() {
        ApiException e = assertThrows(ApiException.class, () ->
                service.buildRoute(42.870, 74.560, 43.5, 75.5));
        assertTrue(e.getMessage().contains("назначения"));
    }

    @Test
    void rejectsInvalidCoordinates() {
        ApiException e = assertThrows(ApiException.class, () ->
                service.buildRoute(100, 74, 42, 74));
        assertEquals(400, e.getStatus().value());
    }
}
