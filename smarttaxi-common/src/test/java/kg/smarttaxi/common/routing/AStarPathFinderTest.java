package kg.smarttaxi.common.routing;

import kg.smarttaxi.common.geo.GeoUtils;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class AStarPathFinderTest {

    private final AStarPathFinder finder = new AStarPathFinder();

    private RoadGraph demoGraph() {
        RoadGraph g = new RoadGraph();
        g.addNode(new RoadNode(1, 42.8700, 74.5600));
        g.addNode(new RoadNode(2, 42.8710, 74.5600));
        g.addNode(new RoadNode(3, 42.8700, 74.5620));
        g.addNode(new RoadNode(4, 42.8710, 74.5620));
        g.addBidirectionalEdge(new RoadEdge(1, 2, 111, 20, "residential"));
        g.addBidirectionalEdge(new RoadEdge(2, 4, 165, 20, "residential"));
        g.addBidirectionalEdge(new RoadEdge(1, 3, 165, 60, "primary"));
        g.addBidirectionalEdge(new RoadEdge(3, 4, 111, 60, "primary"));
        return g;
    }

    @Test
    void prefersFasterRoadOverShorterOne() {
        RouteResult r = finder.findPath(demoGraph(), 1, 4).orElseThrow();

        assertEquals(List.of(1L, 3L, 4L),
                r.nodes().stream().map(RoadNode::id).toList());
        assertEquals(276, r.totalDistanceMeters(), 1e-9);
        assertEquals(276 / (60 / 3.6), r.estimatedTimeSeconds(), 1e-6);
    }

    @Test
    void sameStartAndGoalGivesZeroRoute() {
        RouteResult r = finder.findPath(demoGraph(), 2, 2).orElseThrow();
        assertEquals(1, r.nodes().size());
        assertEquals(0, r.estimatedTimeSeconds());
    }

    @Test
    void unknownNodeGivesEmpty() {
        assertTrue(finder.findPath(demoGraph(), 1, 999).isEmpty());
    }

    @Test
    void respectsOneWayEdges() {
        RoadGraph g = new RoadGraph();
        g.addNode(new RoadNode(1, 42.87, 74.56));
        g.addNode(new RoadNode(2, 42.88, 74.56));
        g.addEdge(new RoadEdge(1, 2, 1000, 50, "primary"));

        assertTrue(finder.findPath(g, 1, 2).isPresent());
        assertTrue(finder.findPath(g, 2, 1).isEmpty());
    }

    @Test
    void excludesClosedEdgeAndFindsAlternative() {
        RoadGraph graph=demoGraph();
        RouteResult route=finder.findPath(graph,1,4,e -> e.fromNodeId()==1&&e.toNodeId()==3
                ? Double.POSITIVE_INFINITY : e.travelTimeSeconds()).orElseThrow();
        assertEquals(List.of(1L,2L,4L),route.nodes().stream().map(RoadNode::id).toList());
    }

    @Test
    void congestionCanChangeBestPathWithoutDoubleApplyingTravelTime() {
        RoadGraph graph=demoGraph();
        RouteResult route=finder.findPath(graph,1,4,e -> {
            double factor=e.fromNodeId()==1&&e.toNodeId()==3?6.0:1.0;
            return e.travelTimeSeconds()*factor;
        }).orElseThrow();
        assertEquals(List.of(1L,2L,4L),route.nodes().stream().map(RoadNode::id).toList());
        assertTrue(route.estimatedTimeSeconds()>0);
    }

    /** A* должен давать ровно ту же стоимость, что эталонный Dijkstra. */
    @Test
    void matchesDijkstraOnRandomGraphs() {
        Random random = new Random(42);
        int size = 15;
        double[] speeds = {10, 20, 30, 50, 60, 90};

        for (int round = 0; round < 5; round++) {

            RoadGraph g = new RoadGraph();

            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    g.addNode(new RoadNode(
                            x * size + y,
                            42.86 + y * 0.002 + random.nextDouble() * 0.0005,
                            74.55 + x * 0.002 + random.nextDouble() * 0.0005));
                }
            }

            for (int x = 0; x < size; x++) {
                for (int y = 0; y < size; y++) {
                    long from = x * size + y;
                    if (x + 1 < size) link(g, random, speeds, from, (x + 1) * size + y);
                    if (y + 1 < size) link(g, random, speeds, from, x * size + y + 1);
                }
            }

            for (int i = 0; i < 40; i++) {
                long a = random.nextInt(size * size);
                long b = random.nextInt(size * size);

                Optional<RouteResult> astar = finder.findPath(g, a, b);
                double expected = dijkstra(g, a, b);

                if (Double.isInfinite(expected)) {
                    assertTrue(astar.isEmpty());
                } else {
                    assertTrue(astar.isPresent());
                    assertEquals(expected,
                            astar.get().estimatedTimeSeconds(), 1e-6);
                }
            }
        }
    }

    private void link(RoadGraph g, Random random, double[] speeds,
                      long a, long b) {
        RoadNode na = g.getNode(a), nb = g.getNode(b);
        double length = GeoUtils.distanceMeters(
                na.latitude(), na.longitude(), nb.latitude(), nb.longitude());
        RoadEdge edge = new RoadEdge(a, b, length,
                speeds[random.nextInt(speeds.length)], "residential");

        if (random.nextInt(5) == 0) {
            g.addEdge(edge); // односторонняя
        } else {
            g.addBidirectionalEdge(edge);
        }
    }

    private double dijkstra(RoadGraph g, long start, long goal) {
        Map<Long, Double> dist = new HashMap<>();
        PriorityQueue<double[]> queue =
                new PriorityQueue<>(Comparator.comparingDouble(a -> a[1]));
        dist.put(start, 0.0);
        queue.add(new double[]{start, 0});

        while (!queue.isEmpty()) {
            double[] top = queue.poll();
            long id = (long) top[0];
            if (top[1] > dist.getOrDefault(id, Double.POSITIVE_INFINITY)) continue;
            if (id == goal) return top[1];
            for (RoadEdge e : g.getOutgoingEdges(id)) {
                double nd = top[1] + e.travelTimeSeconds();
                if (nd < dist.getOrDefault(e.toNodeId(), Double.POSITIVE_INFINITY)) {
                    dist.put(e.toNodeId(), nd);
                    queue.add(new double[]{e.toNodeId(), nd});
                }
            }
        }
        return Double.POSITIVE_INFINITY;
    }
}
