package kg.smarttaxi.common.routing;

import kg.smarttaxi.common.geo.GeoUtils;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class NodeSpatialIndexTest {

    @Test
    void matchesBruteForce() {
        Random random = new Random(7);
        List<RoadNode> nodes = new ArrayList<>();
        for (int i = 0; i < 3000; i++) {
            nodes.add(new RoadNode(i,
                    42.86 + random.nextDouble() * 0.03,
                    74.55 + random.nextDouble() * 0.04));
        }
        NodeSpatialIndex index = new NodeSpatialIndex(nodes);

        for (int i = 0; i < 500; i++) {
            // Часть запросов намеренно вне области данных
            double lat = 42.84 + random.nextDouble() * 0.07;
            double lon = 74.53 + random.nextDouble() * 0.08;
            double max = 500;

            RoadNode expected = null;
            double best = Double.MAX_VALUE;
            for (RoadNode n : nodes) {
                double d = GeoUtils.distanceMeters(
                        lat, lon, n.latitude(), n.longitude());
                if (d < best) { best = d; expected = n; }
            }

            Optional<RoadNode> actual = index.findNearest(lat, lon, max);

            if (best > max) {
                assertTrue(actual.isEmpty(), "ожидали пусто, i=" + i);
            } else {
                assertTrue(actual.isPresent(), "ожидали узел, i=" + i);
                assertEquals(expected.id(), actual.get().id());
            }
        }
    }

    @Test
    void farAwayPointFindsNothing() {
        NodeSpatialIndex index = new NodeSpatialIndex(
                List.of(new RoadNode(1, 42.87, 74.57)));
        assertTrue(index.findNearest(43.5, 75.5, 500).isEmpty());
        assertTrue(index.findNearest(42.8701, 74.5701, 500).isPresent());
    }
}
