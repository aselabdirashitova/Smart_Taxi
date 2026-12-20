
package kg.smarttaxi.backend.traffic;

import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AutomaticTrafficModelTest {

    private AutomaticTrafficModel model() {
        return new AutomaticTrafficModel(
                1.0, 1.2, 1.4, 1.7, 2.0,
                6, 7, 9, 11, 16, 16, 18, 18, 20,
                "чуй,chui,абдрахман,manas"
        );
    }

    private RoadGraph graph(String name) {
        RoadGraph graph = new RoadGraph();
        graph.addNode(new RoadNode(1, 42.870, 74.56));
        graph.addNode(new RoadNode(2, 42.871, 74.56));
        graph.addEdge(new RoadEdge(
                1, 2, 100, 40, "primary", 123, name
        ));
        return graph;
    }

    private double coefficient(
            RoadGraph graph,
            Instant time,
            TrafficScenario scenario
    ) {
        return model().coefficient(
                graph,
                graph.getOutgoingEdges(1).getFirst(),
                time,
                scenario
        );
    }

    private void assertValidCoefficient(double value) {
        assertTrue(
                Set.of(1.0, 1.2, 1.4, 1.7, 2.0).contains(value),
                "Unexpected traffic coefficient: " + value
        );
    }

    @Test
    void weekdayMorningTrafficIsHeavierThanNightTraffic() {
        var graph = graph("проспект Чуй");

        Instant morning = Instant.parse("2026-12-07T02:00:00Z");
        Instant night = Instant.parse("2026-12-07T19:00:00Z");

        double morningTraffic =
                coefficient(graph, morning, TrafficScenario.AUTO);

        double nightTraffic =
                coefficient(graph, night, TrafficScenario.AUTO);

        assertTrue(
                morningTraffic > nightTraffic,
                "Weekday morning traffic should be heavier than night traffic"
        );
    }

    @Test
    void weekendDoesNotUseWeekdayMorningPeak() {
        var graph = graph("проспект Чуй");

        Instant mondayMorning = Instant.parse("2026-12-07T02:00:00Z");
        Instant saturdayMorning = Instant.parse("2026-12-05T02:00:00Z");

        double weekdayTraffic =
                coefficient(graph, mondayMorning, TrafficScenario.AUTO);

        double weekendTraffic =
                coefficient(graph, saturdayMorning, TrafficScenario.AUTO);

        assertEquals(1.0, weekendTraffic);
        assertTrue(
                weekdayTraffic > weekendTraffic,
                "Weekend morning should not have the weekday peak"
        );
    }

    @Test
    void scenarioCanForcePeakAcrossClockBoundary() {
        var graph = graph("улица Абдрахманова");

        Instant night = Instant.parse("2026-12-07T19:00:00Z");

        double automatic =
                coefficient(graph, night, TrafficScenario.AUTO);

        double forcedPeak =
                coefficient(graph, night, TrafficScenario.MORNING_PEAK);

        assertTrue(
                forcedPeak > automatic,
                "Forced morning peak should increase traffic compared with AUTO"
        );
    }

    @Test
    void configuredTimeWindowsReturnValidCoefficients() {
        var graph = graph("обычная улица");

        Instant night = Instant.parse("2026-12-07T23:30:00Z");
        Instant morningGrowth = Instant.parse("2026-12-07T00:30:00Z");
        Instant daytime = Instant.parse("2026-12-07T07:30:00Z");

        double nightValue =
                coefficient(graph, night, TrafficScenario.AUTO);

        double growthValue =
                coefficient(graph, morningGrowth, TrafficScenario.AUTO);

        double daytimeValue =
                coefficient(graph, daytime, TrafficScenario.AUTO);

        assertEquals(1.0, nightValue);
        assertValidCoefficient(growthValue);
        assertValidCoefficient(daytimeValue);
    }

    @Test
    void eveningPeakMovesNorthSouthCorridorPressureSouthbound() {
        var northboundGraph = graph("улица Абдрахманова");

        RoadGraph southboundGraph = new RoadGraph();
        southboundGraph.addNode(new RoadNode(1, 42.871, 74.56));
        southboundGraph.addNode(new RoadNode(2, 42.870, 74.56));
        southboundGraph.addEdge(new RoadEdge(
                1, 2, 100, 40, "primary", 123, "улица Абдрахманова"
        ));

        Instant mondayEvening = Instant.parse("2026-12-07T13:00:00Z");

        double southboundTraffic =
                coefficient(
                        southboundGraph,
                        mondayEvening,
                        TrafficScenario.AUTO
                );

        double northboundTraffic =
                coefficient(
                        northboundGraph,
                        mondayEvening,
                        TrafficScenario.AUTO
                );

        assertTrue(
                southboundTraffic > northboundTraffic,
                "Evening corridor pressure should be stronger southbound"
        );
    }
}
