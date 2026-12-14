package kg.smarttaxi.backend.traffic;

import kg.smarttaxi.common.routing.RoadEdge;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class TrafficEdgeStateTest {
    private final RoadEdge edge=new RoadEdge(1,2,100,40,"primary");

    @Test void automaticCoefficientChangesSpeedExactlyOnce() {
        var state=new TrafficEdgeState(2.0,"SEVERE","EASTBOUND","AUTOMATIC",false,
                Instant.EPOCH,Instant.MAX,null,0);
        assertEquals(20.0,state.effectiveSpeed(edge));
        assertEquals(18.0,state.travelSeconds(edge));
    }

    @Test void observedSpeedOverrideIsNotMultipliedByItsDerivedCoefficientAgain() {
        var state=new TrafficEdgeState(4.0,"VERY_HEAVY","EASTBOUND","AUTOMATIC",false,
                Instant.EPOCH,Instant.MAX,null,10.0);
        assertEquals(10.0,state.effectiveSpeed(edge));
        assertEquals(36.0,state.travelSeconds(edge));
    }

    @Test void closedSegmentHasInfiniteCostForAStar() {
        var state=new TrafficEdgeState(1.0,"SEVERE","NORTHBOUND","MANUAL",true,
                Instant.EPOCH,Instant.MAX,77L,0);
        assertEquals(Double.POSITIVE_INFINITY,state.travelSeconds(edge));
    }
}
