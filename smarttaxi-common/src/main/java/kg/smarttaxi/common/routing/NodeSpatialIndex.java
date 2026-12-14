package kg.smarttaxi.common.routing;

import kg.smarttaxi.common.geo.GeoUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Сеточный индекс для быстрого поиска ближайшего дорожного узла.
 * Вместо полного перебора всех узлов на каждый запрос просматриваются
 * только ближайшие ячейки.
 */
public class NodeSpatialIndex {

    private static final double CELL_DEGREES = 0.005; // ~550 м
    private static final double METERS_PER_DEGREE = 111_000;
    private static final int MAX_RINGS = 500;

    private final Map<Long, List<RoadNode>> cells = new HashMap<>();

    public NodeSpatialIndex(Collection<RoadNode> nodes) {
        for (RoadNode node : nodes) {
            cells.computeIfAbsent(
                    key(cellX(node.longitude()), cellY(node.latitude())),
                    k -> new ArrayList<>()
            ).add(node);
        }
    }

    /**
     * Ближайший узел не дальше maxDistanceMeters от точки.
     * Пусто, если рядом нет ни одного узла.
     */
    public Optional<RoadNode> findNearest(
            double latitude, double longitude, double maxDistanceMeters
    ) {
        double cellMeters = CELL_DEGREES * METERS_PER_DEGREE
                * Math.cos(Math.toRadians(Math.min(89, Math.abs(latitude) + 1)));

        int maxRing = (int) Math.min(
                MAX_RINGS, Math.ceil(maxDistanceMeters / cellMeters) + 1
        );

        int cx = cellX(longitude);
        int cy = cellY(latitude);

        RoadNode best = null;
        double bestDistance = Double.POSITIVE_INFINITY;

        for (int ring = 0; ring <= maxRing; ring++) {

            for (int dx = -ring; dx <= ring; dx++) {
                for (int dy = -ring; dy <= ring; dy++) {

                    // Только граница кольца: внутренние ячейки уже просмотрены
                    if (Math.abs(dx) != ring && Math.abs(dy) != ring) {
                        continue;
                    }

                    List<RoadNode> cell = cells.get(key(cx + dx, cy + dy));

                    if (cell == null) {
                        continue;
                    }

                    for (RoadNode node : cell) {
                        double distance = GeoUtils.distanceMeters(
                                latitude, longitude,
                                node.latitude(), node.longitude()
                        );

                        if (distance < bestDistance) {
                            bestDistance = distance;
                            best = node;
                        }
                    }
                }
            }

            // Всё, что в следующем кольце, не ближе ring * cellMeters
            if (best != null && bestDistance <= ring * cellMeters) {
                break;
            }
        }

        if (best == null || bestDistance > maxDistanceMeters) {
            return Optional.empty();
        }

        return Optional.of(best);
    }

    private static int cellX(double longitude) {
        return (int) Math.floor(longitude / CELL_DEGREES);
    }

    private static int cellY(double latitude) {
        return (int) Math.floor(latitude / CELL_DEGREES);
    }

    private static long key(int cx, int cy) {
        return ((long) cx << 32) | (cy & 0xFFFFFFFFL);
    }
}
