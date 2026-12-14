package kg.smarttaxi.common.routing;

import java.util.*;

public class RoadGraph {

    private final Map<Long, RoadNode> nodes = new HashMap<>();

    private final Map<Long, List<RoadEdge>> adjacencyList =
            new HashMap<>();
    private static final double SPATIAL_CELL_DEGREES = 0.01;
    private final Map<Long,List<RoadNode>> spatialCells = new HashMap<>();

    private int edgeCount;

    private double maxSpeedKmh;

    public void addNode(RoadNode node) {
        nodes.put(node.id(), node);
        adjacencyList.putIfAbsent(node.id(), new ArrayList<>());
        spatialCells.computeIfAbsent(cellKey(node.latitude(),node.longitude()),k->new ArrayList<>()).add(node);
    }

    // Добавление дороги с одним направлением движения
    public void addEdge(RoadEdge edge) {

        if (!nodes.containsKey(edge.fromNodeId())
                || !nodes.containsKey(edge.toNodeId())) {

            throw new IllegalArgumentException(
                    "Сначала необходимо добавить дорожные узлы"
            );
        }

        adjacencyList
                .get(edge.fromNodeId())
                .add(edge);

        edgeCount++;
        maxSpeedKmh = Math.max(maxSpeedKmh, edge.speedKmh());
    }

    // Добавление дороги в обоих направлениях
    public void addBidirectionalEdge(RoadEdge edge) {

        addEdge(edge);

        addEdge(new RoadEdge(
                edge.toNodeId(),
                edge.fromNodeId(),
                edge.lengthMeters(),
                edge.speedKmh(),
                edge.roadType(),
                edge.osmWayId(),
                edge.roadName()
        ));
    }

    public RoadNode getNode(long id) {
        return nodes.get(id);
    }

    public List<RoadEdge> getOutgoingEdges(long nodeId) {
        return adjacencyList.getOrDefault(
                nodeId,
                Collections.emptyList()
        );
    }

    public Collection<RoadNode> getAllNodes() {
        return Collections.unmodifiableCollection(nodes.values());
    }

    /** Spatially bounded candidates for viewport queries; avoids scanning every graph edge. */
    public List<RoadNode> getNodesInBounds(double south,double west,double north,double east) {
        int minX=(int)Math.floor(west/SPATIAL_CELL_DEGREES),maxX=(int)Math.floor(east/SPATIAL_CELL_DEGREES);
        int minY=(int)Math.floor(south/SPATIAL_CELL_DEGREES),maxY=(int)Math.floor(north/SPATIAL_CELL_DEGREES);
        List<RoadNode> result=new ArrayList<>();
        for(int x=minX;x<=maxX;x++)for(int y=minY;y<=maxY;y++) {
            List<RoadNode> cell=spatialCells.get(((long)x<<32)|(y&0xffffffffL));
            if(cell!=null) for(RoadNode node:cell)
                if(node.latitude()>=south&&node.latitude()<=north&&node.longitude()>=west&&node.longitude()<=east)result.add(node);
        }
        return result;
    }

    private static long cellKey(double latitude,double longitude) {
        int x=(int)Math.floor(longitude/SPATIAL_CELL_DEGREES),y=(int)Math.floor(latitude/SPATIAL_CELL_DEGREES);
        return ((long)x<<32)|(y&0xffffffffL);
    }

    public int getNodeCount() {
        return nodes.size();
    }

    public int getEdgeCount() {
        return edgeCount;
    }

    /** Максимальная скорость среди всех рёбер (нужна для эвристики A*). */
    public double getMaxSpeedKmh() {
        return maxSpeedKmh;
    }

    /**
     * Возвращает новый граф, оставляя только самую большую сильно связную
     * компоненту. Между любыми двумя её узлами гарантированно есть маршрут:
     * отпадают тупики односторонних улиц, изолированные участки и острова.
     * Алгоритм Тарьяна, итеративный (без рекурсии, чтобы не получить
     * StackOverflowError на большом графе).
     */
    public RoadGraph largestStronglyConnectedComponent() {

        Map<Long, Integer> index = new HashMap<>();
        Map<Long, Integer> low = new HashMap<>();
        Set<Long> onStack = new HashSet<>();
        Deque<Long> stack = new ArrayDeque<>();

        List<Long> best = List.of();
        int counter = 0;

        for (long root : nodes.keySet()) {

            if (index.containsKey(root)) {
                continue;
            }

            Deque<Frame> calls = new ArrayDeque<>();

            index.put(root, counter);
            low.put(root, counter);
            counter++;
            stack.push(root);
            onStack.add(root);
            calls.push(new Frame(root));

            while (!calls.isEmpty()) {

                Frame frame = calls.peek();
                List<RoadEdge> edges = adjacencyList.get(frame.id);

                if (frame.nextEdge < edges.size()) {

                    long next = edges.get(frame.nextEdge++).toNodeId();

                    if (!index.containsKey(next)) {
                        index.put(next, counter);
                        low.put(next, counter);
                        counter++;
                        stack.push(next);
                        onStack.add(next);
                        calls.push(new Frame(next));
                    } else if (onStack.contains(next)) {
                        low.put(frame.id, Math.min(
                                low.get(frame.id), index.get(next)
                        ));
                    }

                } else {

                    calls.pop();

                    if (low.get(frame.id).equals(index.get(frame.id))) {

                        List<Long> component = new ArrayList<>();
                        long member;

                        do {
                            member = stack.pop();
                            onStack.remove(member);
                            component.add(member);
                        } while (member != frame.id);

                        if (component.size() > best.size()) {
                            best = component;
                        }
                    }

                    if (!calls.isEmpty()) {
                        long parent = calls.peek().id;
                        low.put(parent, Math.min(
                                low.get(parent), low.get(frame.id)
                        ));
                    }
                }
            }
        }

        Set<Long> keep = new HashSet<>(best);
        RoadGraph result = new RoadGraph();

        for (long id : best) {
            result.addNode(nodes.get(id));
        }

        for (long id : best) {
            for (RoadEdge edge : adjacencyList.get(id)) {
                if (keep.contains(edge.toNodeId())) {
                    result.addEdge(edge);
                }
            }
        }

        return result;
    }

    private static final class Frame {
        final long id;
        int nextEdge;

        Frame(long id) {
            this.id = id;
        }
    }
}
