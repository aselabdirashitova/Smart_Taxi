package kg.smarttaxi.backend.simulation;

import kg.smarttaxi.backend.driver.DriverService;
import kg.smarttaxi.backend.traffic.TrafficService;
import kg.smarttaxi.common.routing.AStarPathFinder;
import kg.smarttaxi.common.routing.EdgeTravelTime;
import org.springframework.jdbc.core.JdbcTemplate;
import kg.smarttaxi.common.geo.GeoUtils;
import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.time.Instant;

/**
 * Симуляция поездок: водитель едет по маршруту, найденному A*, со
 * скоростями дорог. Время ускорено (smarttaxi.simulation.speed), поэтому
 * поездка на 10 минут при speed=10 занимает минуту реального времени.
 *
 * Этапы: TO_PICKUP (едет к клиенту) -> WAITING (ждёт) ->
 * TO_DESTINATION (везёт) -> FINISHED (водитель свободен на месте высадки).
 */
@Service
public class SimulationService {

    public enum Phase { TO_PICKUP, WAITING, TO_DESTINATION, FINISHED }

    public interface Listener {
        void onPhaseChanged(long orderId, Phase phase);
    }

    public record Progress(Phase phase, double remainingSeconds) {
    }

    private record Position(double latitude, double longitude, RoadNode lastNode) {
    }

    private static final Logger log =
            LoggerFactory.getLogger(SimulationService.class);

    private static final long TICK_MS = 500;

    private final DriverService driverService;
    private final JdbcTemplate jdbcTemplate;
    private final TrafficService trafficService;
    private final AStarPathFinder pathFinder = new AStarPathFinder();
    @Value("${smarttaxi.simulation.enabled:false}")
    private boolean enabled;
    private final double speed;
    private final double pickupWaitSeconds;
    @Value("${smarttaxi.traffic.reroute-interval-seconds:30}") private double rerouteIntervalSeconds;
    @Value("${smarttaxi.traffic.reroute-improvement-threshold:0.20}") private double rerouteImprovementThreshold;

    private final Map<Long, Trip> trips = new ConcurrentHashMap<>();
    private volatile Listener listener = (orderId, phase) -> { };

    public SimulationService(
            DriverService driverService,
            JdbcTemplate jdbcTemplate,
            TrafficService trafficService,
            @Value("${smarttaxi.simulation.speed:10}") double speed,
            @Value("${smarttaxi.simulation.pickup-wait-seconds:60}")
            double pickupWaitSeconds
    ) {
        this.driverService = driverService;
        this.jdbcTemplate = jdbcTemplate;
        this.trafficService = trafficService;
        this.speed = speed;
        this.pickupWaitSeconds = pickupWaitSeconds;
    }

    public double getSpeed() {
        return speed;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Запускает поездку: путь до клиента и путь с клиентом. */
    public void start(
            long orderId,
            long driverId,
            List<RoadNode> approachPath,
            List<RoadNode> ridePath,
            RoadGraph graph
    ) {
        Instant virtualStart = Instant.now();
        Long runId = jdbcTemplate.queryForObject("""
                INSERT INTO simulation_runs(name,algorithm_name,driver_count,order_count,traffic_level,status)
                VALUES (?,?,?,?,?,'RUNNING') RETURNING id
                """, Long.class, "Демо-поездка " + orderId, "A_STAR_TRAFFIC", 1, 1,
                trafficService.scenario().name());
        EdgeTravelTime costs = trafficService.simulationCosts(graph, virtualStart);
        List<RoadNode> simApproach=reroute(approachPath,graph,costs);
        List<RoadNode> simRide=reroute(ridePath,graph,costs);
        trips.put(orderId, new Trip(
                orderId,
                driverId,
                runId,
                graph,
                virtualStart,
                new Track(simApproach, graph, costs),
                new Track(simRide, graph, costs)
        ));
    }

    private List<RoadNode> reroute(List<RoadNode> original,RoadGraph graph,EdgeTravelTime costs) {
        if(original==null||original.isEmpty())return original;
        return pathFinder.findPath(graph,original.getFirst().id(),original.getLast().id(),costs)
                .map(result->result.nodes()).orElse(original);
    }

    /**
     * Прерывает поездку и освобождает водителя на последнем пройденном
     * узле. false - если поездки уже нет (завершена или отменена).
     */
    public boolean cancelTrip(long orderId) {

        Trip trip = trips.remove(orderId);

        if (trip == null) {
            return false;
        }

        synchronized (trip) {

            if (trip.cancelled || trip.phase == Phase.FINISHED) {
                return false;
            }

            trip.cancelled = true;

            RoadNode node = switch (trip.phase) {
                case TO_PICKUP -> trip.approach.lastPassed(trip.elapsed);
                case WAITING -> trip.approach.end();
                default -> trip.ride.lastPassed(trip.elapsed);
            };

            driverService.releaseAt(trip.driverId, node, trip.runId);
            finishRun(trip, "CANCELLED");
            return true;
        }
    }

    /** Текущий этап и сколько до его конца (модельные секунды). */
    public Optional<Progress> progress(long orderId) {

        Trip trip = trips.get(orderId);

        if (trip == null) {
            return Optional.empty();
        }

        synchronized (trip) {
            double remaining=Math.max(0,phaseLength(trip)-trip.elapsed);
            return Optional.of(new Progress(
                    trip.phase,
                    Double.isFinite(remaining)?remaining:-1
            ));
        }
    }

    /** Продвинуть все поездки на dtSeconds модельных секунд. */
    public void tick(double dtSeconds) {

        for (Trip trip : trips.values()) {

            List<Phase> changes;

            synchronized (trip) {
                trip.virtualTime = trip.virtualTime.plusNanos((long)(Math.max(0,dtSeconds)*1_000_000_000));
                Track moving = trip.phase == Phase.TO_PICKUP ? trip.approach
                        : trip.phase == Phase.TO_DESTINATION ? trip.ride : null;
                if (moving != null) moving.rerouteIfMateriallyBetter(trip.elapsed, dtSeconds,
                        trip.graph, pathFinder, trafficService.simulationCosts(trip.graph, trip.virtualTime),
                        rerouteIntervalSeconds, rerouteImprovementThreshold);
                changes = advance(trip, dtSeconds);
            }

            // Слушатель вызываем вне блокировки поездки: он берёт
            // собственные блокировки (иначе возможна взаимоблокировка
            // с отменой заказа)
            for (Phase phase : changes) {
                listener.onPhaseChanged(trip.orderId, phase);
            }

            if (trip.phase == Phase.FINISHED) {
                trips.remove(trip.orderId);
                finishRun(trip, "COMPLETED");
            }
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void startScheduler() {
        if (!enabled) return;

        ScheduledExecutorService executor =
                Executors.newSingleThreadScheduledExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "simulation");
                    thread.setDaemon(true);
                    return thread;
                });

        long[] last = {System.nanoTime()};

        executor.scheduleWithFixedDelay(() -> {
            try {
                long now = System.nanoTime();
                double realSeconds = (now - last[0]) / 1e9;
                last[0] = now;

                tick(realSeconds * speed);

            } catch (Throwable e) {
                // Планировщик не должен умирать из-за одной ошибки
                log.error("Ошибка симуляции", e);
            }
        }, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);

        log.info("Симуляция запущена, скорость x{}", speed);
    }

    // ---------- Внутренняя логика ----------

    private List<Phase> advance(Trip trip, double dtSeconds) {

        List<Phase> changes = new ArrayList<>();

        if (trip.cancelled) {
            return changes;
        }

        double remaining = dtSeconds;

        while (trip.phase != Phase.FINISHED) {

            double left = phaseLength(trip) - trip.elapsed;

            if (remaining < left) {
                trip.elapsed += remaining;
                placeDriver(trip);
                break;
            }

            // Этап закончился: переходим к следующему
            remaining -= left;
            trip.elapsed = 0;

            trip.phase = switch (trip.phase) {
                case TO_PICKUP -> Phase.WAITING;
                case WAITING -> Phase.TO_DESTINATION;
                default -> Phase.FINISHED;
            };

            changes.add(trip.phase);

            if (trip.phase == Phase.FINISHED) {
                driverService.releaseAt(trip.driverId, trip.ride.end(), trip.runId);
            } else {
                placeDriver(trip);
            }
        }

        return changes;
    }

    private double phaseLength(Trip trip) {
        return switch (trip.phase) {
            case TO_PICKUP -> trip.approach.total();
            case WAITING -> pickupWaitSeconds;
            case TO_DESTINATION -> trip.ride.total();
            case FINISHED -> 0;
        };
    }

    private void placeDriver(Trip trip) {

        Position position = switch (trip.phase) {
            case TO_PICKUP -> trip.approach.at(trip.elapsed);
            case WAITING -> trip.approach.at(trip.approach.total());
            case TO_DESTINATION -> trip.ride.at(trip.elapsed);
            case FINISHED -> null;
        };

        if (position != null) {
            driverService.updatePosition(
                    trip.driverId,
                    position.lastNode(),
                    position.latitude(),
                    position.longitude()
                    , trip.runId
            );
        }
    }

    private static final class Trip {

        final long orderId;
        final long driverId;
        final long runId;
        final RoadGraph graph;
        Instant virtualTime;
        final Track approach;
        final Track ride;

        Phase phase = Phase.TO_PICKUP;
        double elapsed;          // сколько прошло в текущем этапе
        boolean cancelled;

        Trip(long orderId, long driverId, long runId, RoadGraph graph, Instant virtualTime, Track approach, Track ride) {
            this.orderId = orderId;
            this.driverId = driverId;
            this.runId = runId;
            this.graph = graph;
            this.virtualTime = virtualTime;
            this.approach = approach;
            this.ride = ride;
        }
    }

    /** Путь с временем прибытия в каждый узел (по скоростям рёбер). */
    private static final class Track {

        private List<RoadNode> nodes;
        private double[] arrival;
        private double elapsedOffset;
        private double lastRerouteElapsed;
        private boolean blocked;
        private RoadNode blockedAt;

        Track(List<RoadNode> path, RoadGraph graph, EdgeTravelTime costs) {

            if (path == null || path.isEmpty()) {
                throw new IllegalArgumentException("Пустой путь");
            }

            this.nodes = List.copyOf(path);
            this.arrival = new double[nodes.size()];

            for (int i = 1; i < nodes.size(); i++) {
                arrival[i] = arrival[i - 1]
                        + segmentSeconds(graph, nodes.get(i - 1), nodes.get(i), costs);
            }
        }

        double total() {
            return blocked ? Double.POSITIVE_INFINITY : elapsedOffset + arrival[arrival.length - 1];
        }

        RoadNode end() {
            return nodes.get(nodes.size() - 1);
        }

        // Индекс последнего узла, в который уже приехали к моменту t
        private int passedIndex(double t) {
            double localTime=Math.max(0,t-elapsedOffset);

            int index = 0;

            while (index + 1 < arrival.length && arrival[index + 1] <= localTime) {
                index++;
            }

            return index;
        }

        RoadNode lastPassed(double t) {
            if(blocked&&blockedAt!=null)return blockedAt;
            return nodes.get(passedIndex(t));
        }

        Position at(double t) {

            if(blocked&&blockedAt!=null)return new Position(blockedAt.latitude(),blockedAt.longitude(),blockedAt);
            int i = passedIndex(t);
            double localTime=Math.max(0,t-elapsedOffset);
            RoadNode from = nodes.get(i);

            if (i == nodes.size() - 1) {
                return new Position(from.latitude(), from.longitude(), from);
            }

            RoadNode to = nodes.get(i + 1);
            double segment = arrival[i + 1] - arrival[i];
            double fraction = !Double.isFinite(segment) ? 0
                    : segment <= 0 ? 1 : Math.max(0,Math.min(1,(localTime - arrival[i]) / segment));

            return new Position(
                    from.latitude() + fraction * (to.latitude() - from.latitude()),
                    from.longitude() + fraction * (to.longitude() - from.longitude()),
                    from
            );
        }

        private static double segmentSeconds(
                RoadGraph graph, RoadNode from, RoadNode to, EdgeTravelTime costs
        ) {
            double best = Double.POSITIVE_INFINITY;

            for (RoadEdge edge : graph.getOutgoingEdges(from.id())) {
                if (edge.toNodeId() == to.id()) {
                    best = Math.min(best, costs.seconds(edge));
                }
            }

            return best;
        }

        /** Re-evaluate traffic at a throttled node boundary; only switch to a materially better route. */
        boolean rerouteIfMateriallyBetter(double elapsed,double dt,RoadGraph graph,AStarPathFinder finder,
                                           EdgeTravelTime costs,double interval,double threshold) {
            if (elapsed-lastRerouteElapsed<interval || nodes.size()<2) return false;
            int index=passedIndex(elapsed);
            double reached=elapsedOffset+arrival[index];
            if (elapsed-reached>Math.max(8,dt*2)) return false;
            RoadNode current=blocked&&blockedAt!=null?blockedAt:nodes.get(index), goal=end();
            if (current.id()==goal.id()) return false;
            double currentCost=0;
            for(int i=index+1;i<nodes.size();i++) {
                double segment=segmentSeconds(graph,nodes.get(i-1),nodes.get(i),costs);
                currentCost+=segment;
            }
            var candidate=finder.findPath(graph,current.id(),goal.id(),costs);
            lastRerouteElapsed=elapsed;
            if(candidate.isEmpty()) {
                if(!Double.isFinite(currentCost)){blocked=true;blockedAt=current;}
                return false;
            }
            if(Double.isFinite(currentCost) && candidate.get().estimatedTimeSeconds()
                    >= currentCost*(1.0-threshold)) return false;
            nodes=List.copyOf(candidate.get().nodes());
            arrival=new double[nodes.size()];
            for(int i=1;i<nodes.size();i++) arrival[i]=arrival[i-1]
                    +segmentSeconds(graph,nodes.get(i-1),nodes.get(i),costs);
            elapsedOffset=elapsed;
            blocked=false; blockedAt=null;
            return true;
        }
    }

    private void finishRun(Trip trip, String status) {
        jdbcTemplate.update("UPDATE simulation_runs SET status=?,finished_at=CURRENT_TIMESTAMP WHERE id=?",status,trip.runId);
        jdbcTemplate.update("INSERT INTO simulation_metrics(simulation_run_id,metric_name,metric_value,unit) VALUES (?,?,?,?) ON CONFLICT (simulation_run_id,metric_name) DO UPDATE SET metric_value=EXCLUDED.metric_value",
                trip.runId,"trip_duration_seconds",trip.approach.total()+trip.ride.total(),"seconds");
    }
}
