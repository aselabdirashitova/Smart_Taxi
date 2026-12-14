package kg.smarttaxi.backend.map;

import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class OsmRoadGraphServiceParseTest {

    private final OsmRoadGraphService service = new OsmRoadGraphService(
            new ObjectMapper(), "42.860,74.550,42.890,74.590", "/tmp/none");

    private static String node(long id, double lat, double lon) {
        return "{\"type\":\"node\",\"id\":" + id
                + ",\"lat\":" + lat + ",\"lon\":" + lon + "}";
    }

    private static String way(long id, String nodes, String tags) {
        return "{\"type\":\"way\",\"id\":" + id
                + ",\"nodes\":[" + nodes + "],\"tags\":{" + tags + "}}";
    }

    private static String doc(String... elements) {
        return "{\"elements\":[" + String.join(",", elements) + "]}";
    }

    private static final String[] RING_NODES = {
            node(1, 42.870, 74.560), node(2, 42.871, 74.560),
            node(3, 42.871, 74.561)
    };

    private String ring(String tags) {
        return doc(RING_NODES[0], RING_NODES[1], RING_NODES[2],
                way(100, "1,2,3,1", tags));
    }

    @Test
    void twoWayRoadCreatesBothDirections() throws Exception {
        RoadGraph g = service.parseGraph(ring("\"highway\":\"residential\""));
        assertEquals(6, g.getEdgeCount());
    }

    @Test
    void onewayYesCreatesSingleDirection() throws Exception {
        RoadGraph g = service.parseGraph(
                ring("\"highway\":\"residential\",\"oneway\":\"yes\""));
        assertEquals(3, g.getEdgeCount());
        assertEquals(2, g.getOutgoingEdges(1).get(0).toNodeId());
    }

    @Test
    void onewayMinusOneReversesDirection() throws Exception {
        RoadGraph g = service.parseGraph(
                ring("\"highway\":\"residential\",\"oneway\":\"-1\""));
        assertEquals(3, g.getOutgoingEdges(1).get(0).toNodeId());
    }

    @Test
    void motorwayIsImplicitlyOneWay() throws Exception {
        RoadGraph g = service.parseGraph(ring("\"highway\":\"motorway\""));
        assertEquals(3, g.getEdgeCount());
    }

    @Test
    void explicitOnewayNoOverridesRoundaboutDefault() throws Exception {
        RoadGraph g = service.parseGraph(ring(
                "\"highway\":\"residential\",\"junction\":\"roundabout\""));
        assertEquals(3, g.getEdgeCount());
    }

    @Test
    void maxspeedIsParsedIncludingMph() throws Exception {
        RoadGraph g = service.parseGraph(
                ring("\"highway\":\"residential\",\"maxspeed\":\"50\""));
        assertEquals(50, g.getOutgoingEdges(1).get(0).speedKmh());

        RoadGraph mph = service.parseGraph(
                ring("\"highway\":\"residential\",\"maxspeed\":\"30 mph\""));
        assertEquals(48.28, mph.getOutgoingEdges(1).get(0).speedKmh(), 0.01);
    }

    @Test
    void deadEndsAndIslandsAreRemoved() throws Exception {
        String json = doc(
                RING_NODES[0], RING_NODES[1], RING_NODES[2],
                node(5, 42.872, 74.561),   // тупик: въезд есть, выезда нет
                node(6, 42.880, 74.580),   // отдельный островок
                node(7, 42.881, 74.580),
                way(100, "1,2,3,1", "\"highway\":\"residential\""),
                way(101, "3,5", "\"highway\":\"residential\",\"oneway\":\"yes\""),
                way(102, "6,7", "\"highway\":\"residential\"")
        );

        RoadGraph g = service.parseGraph(json);

        Set<Long> ids = g.getAllNodes().stream()
                .map(RoadNode::id).collect(Collectors.toSet());
        assertEquals(Set.of(1L, 2L, 3L), ids);
    }

    @Test
    void overpassRuntimeErrorIsRejected() {
        String json = "{\"remark\":\"runtime error: Query timed out\","
                + "\"elements\":[]}";
        assertThrows(IllegalStateException.class,
                () -> service.parseGraph(json));
    }

    @Test
    void emptyElementsAreRejected() {
        assertThrows(IllegalStateException.class,
                () -> service.parseGraph("{\"elements\":[]}"));
    }

    @Test
    void invalidBboxIsRejected() {
        assertThrows(IllegalArgumentException.class, () ->
                new OsmRoadGraphService(new ObjectMapper(), "1,2,3", ""));
        assertThrows(IllegalArgumentException.class, () ->
                new OsmRoadGraphService(
                        new ObjectMapper(), "42.9,74.5,42.8,74.6", ""));
    }

    @Test
    void getNetworkIs503WhileNotReady() {
        var e = assertThrows(kg.smarttaxi.backend.error.ApiException.class,
                service::getNetwork);
        assertEquals(503, e.getStatus().value());
    }
}
