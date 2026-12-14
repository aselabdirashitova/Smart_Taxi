package kg.smarttaxi.common.routing;

/** Supplies the current traversal time in seconds; positive infinity closes an edge. */
@FunctionalInterface
public interface EdgeTravelTime {
    double seconds(RoadEdge edge);
}
