package kg.smarttaxi.common.routing;

import kg.smarttaxi.common.geo.GeoUtils;

import java.util.*;

public class AStarPathFinder {

    private record SearchState(
            long nodeId,
            double estimatedTotalCost
    ) {}

    public Optional<RouteResult> findPath(
            RoadGraph graph,
            long startNodeId,
            long goalNodeId
    ) {
        return findPath(graph, startNodeId, goalNodeId, RoadEdge::travelTimeSeconds);
    }

    public Optional<RouteResult> findPath(
            RoadGraph graph,
            long startNodeId,
            long goalNodeId,
            EdgeTravelTime edgeTravelTime
    ) {

        RoadNode start = graph.getNode(startNodeId);
        RoadNode goal = graph.getNode(goalNodeId);

        if (start == null || goal == null) {
            return Optional.empty();
        }

        if (startNodeId == goalNodeId) {
            return Optional.of(
                    new RouteResult(List.of(start), 0, 0)
            );
        }

        // Эвристика: прямое расстояние / максимальная скорость ГРАФА.
        // Раньше было захардкожено 160 км/ч, из-за чего A* почти
        // вырождался в Dijkstra и просматривал лишние узлы.
        // Оценка остаётся допустимой и согласованной.
        double maxSpeedMps =
                Math.max(graph.getMaxSpeedKmh(), 1.0) / 3.6;

        PriorityQueue<SearchState> openSet =
                new PriorityQueue<>(
                        Comparator.comparingDouble(
                                SearchState::estimatedTotalCost
                        )
                );

        Map<Long, Double> gScore = new HashMap<>();
        Map<Long, Long> cameFrom = new HashMap<>();
        Map<Long, RoadEdge> cameFromEdge = new HashMap<>();
        Set<Long> closedSet = new HashSet<>();

        gScore.put(startNodeId, 0.0);

        openSet.add(new SearchState(
                startNodeId,
                heuristic(start, goal, maxSpeedMps)
        ));

        while (!openSet.isEmpty()) {

            SearchState currentState = openSet.poll();
            long currentId = currentState.nodeId();

            if (closedSet.contains(currentId)) {
                continue;
            }

            double currentCost = gScore.getOrDefault(
                    currentId,
                    Double.POSITIVE_INFINITY
            );

            if (currentId == goalNodeId) {
                return Optional.of(
                        reconstructPath(
                                graph,
                                startNodeId,
                                goalNodeId,
                                cameFrom,
                                cameFromEdge,
                                currentCost
                        )
                );
            }

            closedSet.add(currentId);

            for (RoadEdge edge : graph.getOutgoingEdges(currentId)) {

                long neighborId = edge.toNodeId();

                if (closedSet.contains(neighborId)) {
                    continue;
                }

                double edgeSeconds = edgeTravelTime.seconds(edge);
                if (!Double.isFinite(edgeSeconds) || edgeSeconds <= 0) continue;
                double tentativeG = currentCost + edgeSeconds;

                double previousG = gScore.getOrDefault(
                        neighborId,
                        Double.POSITIVE_INFINITY
                );

                if (tentativeG < previousG) {

                    cameFrom.put(neighborId, currentId);
                    cameFromEdge.put(neighborId, edge);
                    gScore.put(neighborId, tentativeG);

                    RoadNode neighbor = graph.getNode(neighborId);

                    openSet.add(new SearchState(
                            neighborId,
                            tentativeG
                                    + heuristic(neighbor, goal, maxSpeedMps)
                    ));
                }
            }
        }

        // Маршрут не найден
        return Optional.empty();
    }

    private RouteResult reconstructPath(
            RoadGraph graph,
            long startId,
            long goalId,
            Map<Long, Long> cameFrom,
            Map<Long, RoadEdge> cameFromEdge,
            double totalTime
    ) {

        List<RoadNode> path = new ArrayList<>();
        double totalDistance = 0;
        long currentId = goalId;

        path.add(graph.getNode(currentId));

        while (currentId != startId) {

            RoadEdge edge = cameFromEdge.get(currentId);

            if (edge == null) {
                throw new IllegalStateException(
                        "Не удалось восстановить маршрут"
                );
            }

            totalDistance += edge.lengthMeters();
            currentId = cameFrom.get(currentId);
            path.add(graph.getNode(currentId));
        }

        Collections.reverse(path);

        return new RouteResult(path, totalDistance, totalTime);
    }

    private double heuristic(
            RoadNode from,
            RoadNode to,
            double maxSpeedMps
    ) {
        return GeoUtils.distanceMeters(
                from.latitude(), from.longitude(),
                to.latitude(), to.longitude()
        ) / maxSpeedMps;
    }
}
