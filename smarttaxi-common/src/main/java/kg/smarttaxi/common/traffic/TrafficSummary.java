package kg.smarttaxi.common.traffic;

public record TrafficSummary(
        int loadedSegments,
        int heavySegments,
        int closedSegments,
        double averageEffectiveSpeedKmh,
        int activeManualEvents,
        long activeSimulations,
        String scenario,
        String updatedAt
) { }
