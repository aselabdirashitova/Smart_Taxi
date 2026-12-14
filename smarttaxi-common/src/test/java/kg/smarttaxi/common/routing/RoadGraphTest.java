package kg.smarttaxi.common.routing;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class RoadGraphTest {

    private static void node(RoadGraph g, long id) {
        g.addNode(new RoadNode(id, 42.87 + id * 0.001, 74.56));
    }

    private static Set<Long> ids(RoadGraph g) {
        return g.getAllNodes().stream()
                .map(RoadNode::id).collect(Collectors.toSet());
    }

    @Test
    void keepsOnlyLargestStronglyConnectedComponent() {
        RoadGraph g = new RoadGraph();
        for (long id = 1; id <= 7; id++) node(g, id);

        // Большая компонента 1-2-3
        g.addBidirectionalEdge(new RoadEdge(1, 2, 100, 50, "primary"));
        g.addBidirectionalEdge(new RoadEdge(2, 3, 100, 50, "primary"));
        // Тупик: въехать можно, выехать нельзя
        g.addEdge(new RoadEdge(3, 4, 100, 50, "primary"));
        // Отдельный островок 6-7
        g.addBidirectionalEdge(new RoadEdge(6, 7, 100, 50, "primary"));
        // Узел 5 вообще без дорог

        RoadGraph result = g.largestStronglyConnectedComponent();

        assertEquals(Set.of(1L, 2L, 3L), ids(result));
        assertEquals(4, result.getEdgeCount());
        assertTrue(result.getOutgoingEdges(3).stream()
                .noneMatch(e -> e.toNodeId() == 4));
    }

    @Test
    void oneWayRingIsStronglyConnected() {
        RoadGraph g = new RoadGraph();
        for (long id = 1; id <= 3; id++) node(g, id);
        g.addEdge(new RoadEdge(1, 2, 100, 50, "primary"));
        g.addEdge(new RoadEdge(2, 3, 100, 50, "primary"));
        g.addEdge(new RoadEdge(3, 1, 100, 50, "primary"));

        assertEquals(3, g.largestStronglyConnectedComponent().getNodeCount());
    }

    @Test
    void emptyGraphGivesEmptyResult() {
        assertEquals(0,
                new RoadGraph().largestStronglyConnectedComponent().getNodeCount());
    }

    @Test
    void handlesLongChainWithoutStackOverflow() {
        RoadGraph g = new RoadGraph();
        int n = 200_000;
        for (long id = 0; id < n; id++) {
            g.addNode(new RoadNode(id, 42.0 + id * 1e-6, 74.0));
        }
        for (long id = 0; id < n - 1; id++) {
            g.addBidirectionalEdge(new RoadEdge(id, id + 1, 1, 50, "residential"));
        }
        assertEquals(n, g.largestStronglyConnectedComponent().getNodeCount());
    }

    @Test
    void tracksMaxSpeedAndEdgeCount() {
        RoadGraph g = new RoadGraph();
        node(g, 1);
        node(g, 2);
        g.addBidirectionalEdge(new RoadEdge(1, 2, 100, 40, "primary"));
        assertEquals(40, g.getMaxSpeedKmh());
        assertEquals(2, g.getEdgeCount());
    }
}
