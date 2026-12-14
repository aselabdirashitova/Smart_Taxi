package kg.smarttaxi.backend.order;

import kg.smarttaxi.backend.driver.DispatchService;
import kg.smarttaxi.backend.driver.DriverMatch;
import kg.smarttaxi.backend.error.ApiException;
import kg.smarttaxi.backend.fare.FareService;
import kg.smarttaxi.backend.map.RoadNetwork;
import kg.smarttaxi.backend.map.RoadNetworkProvider;
import kg.smarttaxi.backend.routing.RouteResponse;
import kg.smarttaxi.backend.routing.RoutingService;
import kg.smarttaxi.backend.simulation.SimulationService;
import kg.smarttaxi.common.order.CreateOrderRequest;
import kg.smarttaxi.common.order.OrderStatus;
import kg.smarttaxi.common.order.OrderTracking;
import kg.smarttaxi.common.order.TaxiOrder;
import kg.smarttaxi.backend.entity.Tariff;
import kg.smarttaxi.backend.fare.TariffService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import kg.smarttaxi.backend.auth.User;
import kg.smarttaxi.backend.auth.UserRepository;
import kg.smarttaxi.backend.entity.OrderEntity;
import kg.smarttaxi.backend.repository.OrderRepository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import kg.smarttaxi.backend.driver.DriverOrderService;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class OrderService {

    private static final Logger log =
            LoggerFactory.getLogger(OrderService.class);

    private final RoutingService routingService;
    private final FareService fareService;
    private final TariffService tariffService;
    private final DispatchService dispatchService;
    private final SimulationService simulation;
    private final RoadNetworkProvider networkProvider;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    private final DriverOrderService driverOrders;
    private final boolean simulationEnabled;

    public OrderService(
        RoutingService routingService,
	    FareService fareService,
	    TariffService tariffService,
	    DispatchService dispatchService,
        SimulationService simulation,
        RoadNetworkProvider networkProvider,
		OrderRepository orderRepository,
        UserRepository userRepository,
        JdbcTemplate jdbcTemplate,
        PlatformTransactionManager transactionManager,
        DriverOrderService driverOrders,
        @Value("${smarttaxi.simulation.enabled:false}") boolean simulationEnabled
    ) {
        this.driverOrders = driverOrders;
        this.simulationEnabled = simulationEnabled;
        this.routingService = routingService;
        this.fareService = fareService;
	    this.tariffService = tariffService;
        this.dispatchService = dispatchService;
        this.simulation = simulation;
        this.networkProvider = networkProvider;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);

        // Симуляция сообщает, когда у поездки меняется этап
        simulation.setListener(this::onPhaseChanged);
    }


    @Transactional
    public TaxiOrder create(CreateOrderRequest request, Long passengerId) {

        // Проверяем пассажира
        User passenger = userRepository.findById(passengerId)
                .orElseThrow(() ->
                        new ApiException(HttpStatus.NOT_FOUND, "Пользователь не найден"));

        if (!"PASSENGER".equals(passenger.getRole())) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Заказывать такси могут только пассажиры");
        }

        // Устанавливаем контекст для триггеров PostgreSQL
        jdbcTemplate.queryForObject(
                "SELECT set_config('smarttaxi.user_id', ?, true)",
                String.class,
                passengerId.toString()
        );

        jdbcTemplate.queryForObject(
                "SELECT set_config('smarttaxi.reason', ?, true)",
                String.class,
                "Создание заказа пассажиром"
        );

        // Строим маршрут
        RouteResponse trip = routingService.buildRoute(
                request.pickupLat(), request.pickupLon(),
                request.destinationLat(), request.destinationLon()
        );

        String tariffCode = request.tariffCode();

        if (tariffCode == null || tariffCode.isBlank()) {
            tariffCode = "ECONOMY";
        }

        Tariff tariff = tariffService.getActiveTariffByCode(tariffCode);

        double price = fareService.calculate(
                tariff,
                trip.totalDistanceMeters(),
                trip.estimatedTimeSeconds()
        );

        RoadNetwork network = networkProvider.getNetwork();

        Optional<DriverMatch> match = dispatchService.assignNearest(
                network, trip.startNodeId(), tariff.getVehicleClass(),
                tariff.getMaxPickupMinutes() == null ? null : tariff.getMaxPickupMinutes().doubleValue()
        );

        String pickupAddress = request.pickupAddress();
        String destinationAddress = request.destinationAddress();
        if (pickupAddress == null || pickupAddress.isBlank()
                || destinationAddress == null || destinationAddress.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Для заказа необходимо определить адрес подачи и назначения");
        }

        // Создаём запись с обязательным начальным статусом CREATED
        OrderEntity entity = new OrderEntity();
        entity.setPassenger(passenger);
        entity.setTariff(tariff);
        entity.setStatus("CREATED");

        entity.setPickupAddress(pickupAddress);
        entity.setPickupLatitude(BigDecimal.valueOf(request.pickupLat()));
        entity.setPickupLongitude(BigDecimal.valueOf(request.pickupLon()));

        entity.setDestinationAddress(destinationAddress);
        entity.setDestinationLatitude(BigDecimal.valueOf(request.destinationLat()));
        entity.setDestinationLongitude(BigDecimal.valueOf(request.destinationLon()));

        entity.setEstimatedDistanceKm(
                BigDecimal.valueOf(trip.totalDistanceMeters() / 1000.0)
                        .setScale(2, java.math.RoundingMode.HALF_UP)
        );

        entity.setEstimatedDurationMinutes(
                Math.max(1, (int) Math.ceil(trip.estimatedTimeSeconds() / 60.0))
        );

        entity.setEstimatedFare(
                BigDecimal.valueOf(price).setScale(2, java.math.RoundingMode.HALF_UP)
        );

        // Сохраняем CREATED
        entity = orderRepository.saveAndFlush(entity);

        // Переводим в SEARCHING
        entity.setStatus("SEARCHING");
        entity = orderRepository.saveAndFlush(entity);

        long savedOrderId=entity.getId();
        match.ifPresent(m -> driverOrders.assigned(savedOrderId,m));

        // Сохраняем результат поиска водителя
        entity.setStatus(match.isPresent()
                ? "DRIVER_ASSIGNED"
                : "NO_DRIVER_FOUND");

        entity = orderRepository.saveAndFlush(entity);

        // Используем настоящий ID из PostgreSQL
        TaxiOrder order = new TaxiOrder(
                entity.getId(),
                request.pickupLat(), request.pickupLon(),
                request.destinationLat(), request.destinationLon(),
                trip.totalDistanceMeters(),
                trip.estimatedTimeSeconds(),
                price,
                match.isPresent()
                        ? OrderStatus.DRIVER_ASSIGNED
                        : OrderStatus.NO_DRIVERS,
                match.map(DriverMatch::driver).orElse(null),
                match.map(DriverMatch::etaSeconds).orElse(0.0)
        );

        if (simulationEnabled && match.isPresent()) {
            DriverMatch m=match.get();
            // Never expose an uncommitted order to the simulation thread.
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() {
                    simulation.start(order.id(),m.driver().id(),m.route(),trip.nodes(),network.graph());
                }
            });
        }

        log.info("Заказ №{} сохранён в PostgreSQL: {} сом, водитель {}",
                order.id(),
                Math.round(price),
                match.map(m -> m.driver().name()).orElse("не найден"));

        return order;
    }


    public TaxiOrder get(long id, Long passengerId) {
        OrderEntity entity = orderRepository.findByIdAndPassenger_Id(id, passengerId)
                .orElseThrow(() ->
                        new ApiException(HttpStatus.NOT_FOUND, "Заказ не найден"));

        OrderStatus status = switch (entity.getStatus()) {
            case "DRIVER_ASSIGNED", "ACCEPTED" -> OrderStatus.DRIVER_ASSIGNED;
            case "ARRIVED" -> OrderStatus.DRIVER_ARRIVED;
            case "IN_PROGRESS" -> OrderStatus.IN_PROGRESS;
            case "COMPLETED" -> OrderStatus.COMPLETED;
            case "CANCELLED" -> OrderStatus.CANCELLED;
            case "NO_DRIVER_FOUND" -> OrderStatus.NO_DRIVERS;
            default -> OrderStatus.NO_DRIVERS;
        };

        return new TaxiOrder(
                entity.getId(),
                entity.getPickupLatitude().doubleValue(),
                entity.getPickupLongitude().doubleValue(),
                entity.getDestinationLatitude().doubleValue(),
                entity.getDestinationLongitude().doubleValue(),
                entity.getEstimatedDistanceKm().doubleValue() * 1000,
                entity.getEstimatedDurationMinutes() * 60.0,
                entity.getEstimatedFare().doubleValue(),
                status,
                driverOrders.assignedDriver(id),
                0
        );
    }
    public java.util.List<OrderHistoryItem> getHistory(Long passengerId) {
        return orderRepository.findAllByPassenger_IdOrderByCreatedAtDesc(passengerId)
                .stream()
                .map(entity -> new OrderHistoryItem(
                        entity.getId(),
                        entity.getStatus(),
                        entity.getPickupAddress(),
                        entity.getDestinationAddress(),
                        entity.getEstimatedFare(),
                        entity.getEstimatedDistanceKm(),
                        entity.getEstimatedDurationMinutes(),
                        entity.getCreatedAt()
                ))
                .toList();
    }

    /** Заказ и сколько осталось до конца текущего этапа. */
    public OrderTracking tracking(long id, Long passengerId) {
        TaxiOrder order = get(id, passengerId);

        double remainingSeconds = simulation.progress(id)
                .map(SimulationService.Progress::remainingSeconds)
                .orElse(0.0);

        return new OrderTracking(
                order,
                simulationEnabled ? remainingSeconds : -1,
                simulationEnabled ? simulation.getSpeed() : 1
        );
    }

    /**
     * Отмена возможна, пока поездка не началась. Освобождает водителя
     * на том месте, где он сейчас. Повторная отмена безопасна.
     */
    @Transactional
    public TaxiOrder cancel(long id, Long passengerId) {
        jdbcTemplate.queryForList("SELECT id FROM orders WHERE id=? FOR UPDATE",id);
        OrderEntity entity = orderRepository.findByIdAndPassenger_Id(id, passengerId)
                .orElseThrow(() ->
                        new ApiException(HttpStatus.NOT_FOUND, "Заказ не найден"));

        if ("CANCELLED".equals(entity.getStatus())) {
            return get(id, passengerId);
        }

        if ("COMPLETED".equals(entity.getStatus())
                || "IN_PROGRESS".equals(entity.getStatus())) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Этот заказ уже нельзя отменить");
        }

        jdbcTemplate.queryForObject(
                "SELECT set_config('smarttaxi.user_id', ?, true)",
                String.class,
                passengerId.toString()
        );

        jdbcTemplate.queryForObject(
                "SELECT set_config('smarttaxi.reason', ?, true)",
                String.class,
                "Отмена заказа пассажиром"
        );

        simulation.cancelTrip(id);

        entity.setStatus("CANCELLED");
        orderRepository.saveAndFlush(entity);

        return get(id, passengerId);
    }

    // Simulation uses exactly the same persistent lifecycle as manual driving.
    private void onPhaseChanged(long orderId, SimulationService.Phase phase) {
        transactionTemplate.executeWithoutResult(transaction -> {
            java.util.List<String> states=jdbcTemplate.query("SELECT status FROM orders WHERE id=? FOR UPDATE",
                    (rs,n)->rs.getString(1),orderId);
            if(states.isEmpty() || java.util.Set.of("CANCELLED","COMPLETED","NO_DRIVER_FOUND").contains(states.getFirst())) return;
            java.util.List<Long> ids=jdbcTemplate.query("SELECT selected_driver_id FROM dispatch_runs WHERE order_id=? AND status='DRIVER_SELECTED'",
                    (rs,n)->rs.getLong(1),orderId);
            if(ids.isEmpty()) return;
            long driverId=ids.getFirst();
            Long userId=jdbcTemplate.queryForObject("SELECT user_id FROM driver_profiles WHERE id=?",Long.class,driverId);
            jdbcTemplate.queryForObject("SELECT set_config('smarttaxi.user_id',?,true)",String.class,userId.toString());
            jdbcTemplate.queryForObject("SELECT set_config('smarttaxi.reason',?,true)",String.class,"Симуляция поездки");
            String target=switch(phase) {
                case TO_PICKUP -> "DRIVER_ASSIGNED";
                case WAITING -> "ARRIVED";
                case TO_DESTINATION -> "IN_PROGRESS";
                case FINISHED -> "COMPLETED";
            };
            if(target.equals(states.getFirst())) return;
            if("DRIVER_ASSIGNED".equals(states.getFirst()) && "ARRIVED".equals(target))
                driverOrders.advance(orderId,driverId,"ACCEPTED");
            driverOrders.advance(orderId,driverId,target);
        });
    }
}
