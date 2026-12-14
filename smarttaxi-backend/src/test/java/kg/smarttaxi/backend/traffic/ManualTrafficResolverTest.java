package kg.smarttaxi.backend.traffic;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ManualTrafficResolverTest {
    private static ManualTrafficOverride event(long id,int priority,String direction,
            Instant created,Instant start,Instant end,double coefficient,boolean closed) {
        TrafficEdgeState state=new TrafficEdgeState(coefficient,"HEAVY",direction,"MANUAL",closed,
                created,end,77L,0);
        return new ManualTrafficOverride(id,priority,created,start,end,state);
    }

    @Test void explicitPriorityWinsAndTieBreakIsStableByCreationThenId() {
        Instant now=Instant.parse("2026-12-06T12:00:00Z");
        var low=event(1,3,"BOTH",now.minusSeconds(2),now.minusSeconds(10),now.plusSeconds(100),1.4,false);
        var highLater=event(2,9,"BOTH",now.minusSeconds(1),now.minusSeconds(10),now.plusSeconds(100),2.0,true);
        var highEarlier=event(3,9,"BOTH",now.minusSeconds(3),now.minusSeconds(10),now.plusSeconds(100),1.7,false);
        assertEquals(1.7,ManualTrafficResolver.resolve(List.of(low,highLater,highEarlier),now,"NORTHBOUND").coefficient());
    }

    @Test void expiredDisabledWindowAndWrongDirectionDoNotApply() {
        Instant now=Instant.parse("2026-12-06T12:00:00Z");
        var expired=event(1,99,"BOTH",now.minusSeconds(30),now.minusSeconds(50),now.minusSeconds(1),2.0,true);
        var otherDirection=event(2,99,"SOUTHBOUND",now.minusSeconds(2),now.minusSeconds(10),now.plusSeconds(5),1.7,false);
        assertNull(ManualTrafficResolver.resolve(List.of(expired,otherDirection),now,"NORTHBOUND"));
    }

    @Test void manualEventTakesEffectAtStartAndStopsAtEnd() {
        Instant start=Instant.parse("2026-12-06T12:00:00Z");
        var event=event(1,1,"BOTH",start,start,start.plusSeconds(5),1.4,false);
        assertNull(ManualTrafficResolver.resolve(List.of(event),start.minusMillis(1),"EASTBOUND"));
        assertEquals(1.4,ManualTrafficResolver.resolve(List.of(event),start,"EASTBOUND").coefficient());
        assertNull(ManualTrafficResolver.resolve(List.of(event),start.plusSeconds(5),"EASTBOUND"));
    }
}
