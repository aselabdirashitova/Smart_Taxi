package kg.smarttaxi.backend.driver;

import kg.smarttaxi.common.driver.*;
import kg.smarttaxi.backend.error.ApiException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in checks against the existing schema and triggers. Every fixture is rolled back. */
@EnabledIfEnvironmentVariable(named="SMARTTAXI_TEST_DB_URL",matches=".+")
@org.springframework.boot.test.context.SpringBootTest(properties={
    "spring.datasource.url=${SMARTTAXI_TEST_DB_URL}",
    "spring.datasource.username=${SMARTTAXI_TEST_DB_USER}",
    "spring.datasource.password=${SMARTTAXI_TEST_DB_PASSWORD}",
    "smarttaxi.simulation.enabled=false",
    "smarttaxi.jwt.secret=dGVzdC1vbmx5LW5vbi1wcm9kdWN0aW9uLWtleS0zMi1ieXRlcy1sb25n",
    "spring.jpa.show-sql=false"
})
class DriverPostgresTest {
    @org.springframework.beans.factory.annotation.Autowired JdbcTemplate db;
    TransactionTemplate tx;
    @org.springframework.beans.factory.annotation.Autowired DriverAccountService accounts;
    @org.springframework.beans.factory.annotation.Autowired DriverOrderService orders;
    @org.springframework.beans.factory.annotation.Autowired kg.smarttaxi.backend.admin.AdminDashboardService dashboard;
    @org.springframework.beans.factory.annotation.Autowired kg.smarttaxi.backend.order.OrderService passengerOrders;
    @org.springframework.beans.factory.annotation.Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;
    @org.springframework.beans.factory.annotation.Autowired jakarta.persistence.EntityManager em;
    @org.springframework.test.context.bean.override.mockito.MockitoBean kg.smarttaxi.backend.map.OsmRoadGraphService network;
    @org.springframework.beans.factory.annotation.Autowired kg.smarttaxi.backend.simulation.SimulationService simulation;
    long userId,passengerId,driverId,orderId,tariffId;
    @BeforeEach void setup() {
        String databaseName=db.queryForObject("SELECT current_database()",String.class);
        Assumptions.assumeTrue(databaseName != null && databaseName.toLowerCase(java.util.Locale.ROOT).contains("test"),
                "PostgreSQL integration tests require a dedicated database with 'test' in its name");
        tx=new TransactionTemplate(transactionManager);
        var graph=new kg.smarttaxi.common.routing.RoadGraph();
        graph.addNode(new kg.smarttaxi.common.routing.RoadNode(1,1,1));
        graph.addNode(new kg.smarttaxi.common.routing.RoadNode(2,1.001,1.001));
        graph.addBidirectionalEdge(new kg.smarttaxi.common.routing.RoadEdge(1,2,160,40,"residential"));
        org.mockito.Mockito.when(network.getNetwork()).thenReturn(new kg.smarttaxi.backend.map.RoadNetwork(graph,
                new kg.smarttaxi.common.routing.NodeSpatialIndex(graph.getAllNodes())));
    }
    void fixture() {
        String suffix=Long.toString(System.nanoTime()).substring(5);
        userId=db.queryForObject("INSERT INTO users(full_name,phone,password_hash,role) VALUES ('Driver integration test',?,'unused-hash','DRIVER') RETURNING id",Long.class,"+1"+suffix);
        passengerId=db.queryForObject("INSERT INTO users(full_name,phone,password_hash,role) VALUES ('Passenger integration test',?,'unused-hash','PASSENGER') RETURNING id",Long.class,"+2"+suffix);
        driverId=db.queryForObject("INSERT INTO driver_profiles(user_id) VALUES (?) RETURNING id",Long.class,userId);
        db.update("INSERT INTO vehicles(driver_id,plate_number,brand,model,color,vehicle_class,active) VALUES (?,?,'Test','Car','white','ECONOMY',true)",driverId,"TEST"+suffix);
        tariffId=db.queryForObject("SELECT id FROM tariffs WHERE code='ECONOMY' AND active ORDER BY id LIMIT 1",Long.class);
    }
    void assign() {
        accounts.location(userId,new DriverLocationRequest(42.87,74.57,"GPS"));
        accounts.shift(userId,true);
        accounts.context(passengerId,"Integration test");
        orderId=db.queryForObject("""
            INSERT INTO orders(passenger_id,tariff_id,pickup_address,pickup_latitude,pickup_longitude,
               destination_address,destination_latitude,destination_longitude,estimated_distance_km,
               estimated_duration_minutes,estimated_fare) VALUES (?,?,'A',42.87,74.57,'B',42.88,74.58,2,5,120) RETURNING id
            """,Long.class,passengerId,tariffId);
        db.update("UPDATE orders SET status='SEARCHING' WHERE id=?",orderId);
        accounts.lock(userId);
        orders.assigned(orderId,new DriverMatch(new Driver(driverId,"Test","Car","TEST",0,42.87,74.57,DriverStatus.AVAILABLE),1,1,java.util.List.of()));
        db.update("UPDATE orders SET status='DRIVER_ASSIGNED' WHERE id=?",orderId);
    }
    @Test void fullLifecycleUsesRealTriggersAndIsIdempotent() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var before=dashboard.summary();
            fixture();
            assertThrows(ApiException.class,()->accounts.shift(userId,true));
            assign();
            assertEquals(DriverStatus.OFFERED,accounts.profile(userId).status());
            assertEquals(orderId,orders.current(userId).id());
            assertThrows(ApiException.class,()->accounts.shift(userId,false));
            assertThrows(ApiException.class,()->orders.action(userId,orderId,"start"));
            orders.action(userId,orderId,"accept"); orders.action(userId,orderId,"accept");
            assertEquals(DriverStatus.BUSY,accounts.profile(userId).status());
            orders.action(userId,orderId,"arrive"); orders.action(userId,orderId,"start");
            orders.action(userId,orderId,"complete"); orders.action(userId,orderId,"complete");
            assertNull(orders.current(userId));
            var p=accounts.profile(userId);
            assertEquals(DriverStatus.AVAILABLE,p.status()); assertEquals(1,p.completedOrders());
            var after=dashboard.summary();
            assertEquals(before.passengers()+1,after.passengers());
            assertEquals(before.drivers()+1,after.drivers());
            assertEquals(before.activeDrivers()+1,after.activeDrivers());
            assertEquals(before.orders()+1,after.orders());
            assertEquals(before.completedTrips()+1,after.completedTrips());
            assertEquals(before.cancelledTrips(),after.cancelledTrips());
            assertEquals(1,p.tripsToday()); assertEquals(0,p.earningsToday().compareTo(db.queryForObject(
                    "SELECT 120-ROUND(120*commission_rate,2) FROM tariffs WHERE id=?",java.math.BigDecimal.class,tariffId)));
            assertEquals(1,db.queryForObject("SELECT count(*) FROM trips WHERE order_id=?",Integer.class,orderId));
            accounts.shift(userId,false); assertEquals(DriverStatus.OFFLINE,accounts.profile(userId).status());
        });
    }
    @Test void cancellationReleasesOfferedDriverAndProtectsOwnership() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly(); fixture(); assign();
            // A passenger identity cannot act as the assigned driver, even with a known order id.
            assertThrows(ApiException.class,()->orders.action(passengerId,orderId,"accept"));
            db.update("UPDATE orders SET status='CANCELLED' WHERE id=?",orderId);
            assertNull(orders.current(userId)); assertEquals(DriverStatus.AVAILABLE,accounts.profile(userId).status());
            assertThrows(ApiException.class,()->orders.action(userId,orderId,"accept"));
        });
    }
    @Test void acceptedCancellationUsesTripTriggerToReleaseDriver() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var before=dashboard.summary();
            fixture(); assign(); orders.action(userId,orderId,"accept");
            db.update("UPDATE orders SET status='CANCELLED' WHERE id=?",orderId);
            assertEquals("CANCELLED",db.queryForObject("SELECT status FROM trips WHERE order_id=?",String.class,orderId));
            assertEquals(DriverStatus.AVAILABLE,accounts.profile(userId).status());
            var after=dashboard.summary();
            assertEquals(before.orders()+1,after.orders());
            assertEquals(before.cancelledTrips()+1,after.cancelledTrips());
            assertEquals(before.completedTrips(),after.completedTrips());
        });
    }
    @Test void passengerCreationAndTrackingSeeManualDriverActionsAfterRestartOfServices() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly(); fixture();
            accounts.location(userId,new DriverLocationRequest(1,1,"MANUAL")); accounts.shift(userId,true);
            var created=passengerOrders.create(new kg.smarttaxi.common.order.CreateOrderRequest(1,1,1.001,1.001),passengerId);
            orderId=created.id(); assertNotNull(created.driver()); assertEquals(driverId,created.driver().id());
            assertEquals(orderId,orders.current(userId).id());
            // New service instances recover ownership and state solely from PostgreSQL.
            var recovered=new DriverOrderService(db,accounts,false);
            assertEquals(orderId,recovered.current(userId).id());
            orders.action(userId,orderId,"accept"); orders.action(userId,orderId,"arrive");
            em.clear();
            assertEquals(kg.smarttaxi.common.order.OrderStatus.DRIVER_ARRIVED,passengerOrders.get(orderId,passengerId).status());
            orders.action(userId,orderId,"start"); em.clear();
            assertEquals(kg.smarttaxi.common.order.OrderStatus.IN_PROGRESS,passengerOrders.tracking(orderId,passengerId).order().status());
            orders.action(userId,orderId,"complete"); em.clear();
            assertEquals(kg.smarttaxi.common.order.OrderStatus.COMPLETED,passengerOrders.get(orderId,passengerId).status());
            assertEquals(1,accounts.profile(userId).completedOrders());
        });
    }

    @Test void simulationStillCompletesThroughPersistentTripLifecycle() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly(); fixture();
            accounts.location(userId,new DriverLocationRequest(1,1,"MANUAL")); accounts.shift(userId,true);
            var created=passengerOrders.create(new kg.smarttaxi.common.order.CreateOrderRequest(1,1,1.001,1.001),passengerId);
            var graph=network.getNetwork().graph();
            simulation.start(created.id(),driverId,java.util.List.of(graph.getNode(1)),
                    java.util.List.of(graph.getNode(1),graph.getNode(2)),graph);
            simulation.tick(1000);
            em.clear();
            assertEquals(kg.smarttaxi.common.order.OrderStatus.COMPLETED,passengerOrders.get(created.id(),passengerId).status());
            assertEquals(DriverStatus.AVAILABLE,accounts.profile(userId).status());
            assertEquals(1,accounts.profile(userId).completedOrders());
        });
    }

}
