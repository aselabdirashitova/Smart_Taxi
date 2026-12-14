
package kg.smarttaxi.common.routing;

import java.util.List;

public record RouteResult(
        List<RoadNode> nodes,
        double totalDistanceMeters,
        double estimatedTimeSeconds
) {

    public RouteResult {
        nodes = List.copyOf(nodes);
    }
}
