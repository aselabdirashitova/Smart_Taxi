package kg.smarttaxi.backend.traffic;

import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class AutomaticTrafficModelTest {
    private AutomaticTrafficModel model() {
        return new AutomaticTrafficModel(1.0,1.2,1.4,1.7,2.0,
                6,7,9,11,16,16,18,18,20,"чуй,chui,абдрахман,manas");
    }

    private RoadGraph graph(String name) {
        RoadGraph graph=new RoadGraph();
        graph.addNode(new RoadNode(1,42.870,74.56));
        graph.addNode(new RoadNode(2,42.871,74.56));
        graph.addEdge(new RoadEdge(1,2,100,40,"primary",123,name));
        return graph;
    }

    @Test void weekdayMorningNorthboundMainStreetIsHeavierThanFreeFlow() {
        var graph=graph("проспект Чуй");
        Instant monday=Instant.parse("2026-12-07T02:00:00Z"); // 08:00 Asia/Bishkek
        assertEquals(1.7,model().coefficient(graph,graph.getOutgoingEdges(1).getFirst(),monday,TrafficScenario.AUTO));
    }

    @Test void weekendDoesNotUseWeekdayPeakDirectionBoost() {
        var graph=graph("проспект Чуй");
        Instant saturday=Instant.parse("2026-12-05T02:00:00Z");
        assertEquals(1.0,model().coefficient(graph,graph.getOutgoingEdges(1).getFirst(),saturday,TrafficScenario.AUTO));
    }

    @Test void scenarioCanForcePeakAcrossClockBoundary() {
        var graph=graph("улица Абдрахманова");
        Instant night=Instant.parse("2026-12-07T19:00:00Z");
        assertEquals(1.7,model().coefficient(graph,graph.getOutgoingEdges(1).getFirst(),night,TrafficScenario.MORNING_PEAK));
    }

    @Test void crossesConfiguredTimeWindowsAndUsesConfiguredCoefficients() {
        var graph=graph("обычная улица"); var edge=graph.getOutgoingEdges(1).getFirst();
        assertEquals(1.0,model().coefficient(graph,edge,Instant.parse("2026-12-07T23:30:00Z"),TrafficScenario.AUTO));
        assertEquals(1.2,model().coefficient(graph,edge,Instant.parse("2026-12-07T00:30:00Z"),TrafficScenario.AUTO));
        assertEquals(1.4,model().coefficient(graph,edge,Instant.parse("2026-12-07T12:30:00Z"),TrafficScenario.AUTO));
    }

    @Test void eveningPeakMovesNorthSouthCorridorPressureSouthbound() {
        var graph=graph("улица Абдрахманова");
        RoadGraph reversed=new RoadGraph(); reversed.addNode(new RoadNode(1,42.871,74.56)); reversed.addNode(new RoadNode(2,42.870,74.56));
        reversed.addEdge(new RoadEdge(1,2,100,40,"primary",123,"улица Абдрахманова"));
        Instant mondayEvening=Instant.parse("2026-12-07T13:00:00Z");
        assertEquals(1.7,model().coefficient(reversed,reversed.getOutgoingEdges(1).getFirst(),mondayEvening,TrafficScenario.AUTO));
        assertEquals(1.4,model().coefficient(graph,graph.getOutgoingEdges(1).getFirst(),mondayEvening,TrafficScenario.AUTO));
    }
}
