package kg.smarttaxi.common.traffic;

import java.time.Instant;

public record TrafficEventRequest(
        Long roadEdgeId,
        String direction,
        String congestionLevel,
        Double coefficient,
        Instant startsAt,
        Instant endsAt,
        String reason,
        boolean closed,
        int priority,
        boolean enabled
) { }
