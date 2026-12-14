
package kg.smarttaxi.backend.routing;

import kg.smarttaxi.common.routing.RoadNode;

import java.util.List;

public record RouteResponse(
        long startNodeId,
        long endNodeId,
        double startSnapDistanceMeters,
        double endSnapDistanceMeters,
        List<RoadNode> nodes,
        double totalDistanceMeters,
        double estimatedTimeSeconds
) {
    public RouteResponse {
        nodes = List.copyOf(nodes);
    }
}
