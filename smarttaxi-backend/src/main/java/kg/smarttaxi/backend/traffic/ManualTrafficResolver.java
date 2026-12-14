package kg.smarttaxi.backend.traffic;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

final class ManualTrafficResolver {
    private ManualTrafficResolver() { }

    static TrafficEdgeState resolve(List<ManualTrafficOverride> overrides,
                                    Instant at,String direction) {
        return overrides.stream()
                .filter(o -> !at.isBefore(o.startsAt()) && at.isBefore(o.endsAt()))
                .filter(o -> "BOTH".equals(o.state().direction()) || o.state().direction().equals(direction))
                .sorted(Comparator.comparingInt(ManualTrafficOverride::priority).reversed()
                        .thenComparing(ManualTrafficOverride::createdAt)
                        .thenComparingLong(ManualTrafficOverride::eventId))
                .map(ManualTrafficOverride::state)
                .findFirst().orElse(null);
    }
}
