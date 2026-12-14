package kg.smarttaxi.backend.driver;

import kg.smarttaxi.backend.map.RoadNetwork;
import kg.smarttaxi.common.driver.Driver;
import kg.smarttaxi.common.driver.DriverStatus;
import kg.smarttaxi.common.routing.NodeSpatialIndex;
import kg.smarttaxi.common.routing.RoadEdge;
import kg.smarttaxi.common.routing.RoadGraph;
import kg.smarttaxi.common.routing.RoadNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DispatchPickupLimitTest {
    private final DriverService drivers = mock(DriverService.class);
    private final DispatchService dispatch = new DispatchService(drivers);

    @Test
    void doesNotAssignDriverWhoseRoadEtaExceedsTariffLimit() {
        RoadNetwork network = network();
        Driver driver = new Driver(4, "test", "car", "plate", 1,
                42.8700, 74.5700, DriverStatus.AVAILABLE);
        when(drivers.availableDrivers()).thenReturn(List.of(driver));
        when(drivers.suitsTariff(4, "ECONOMY")).thenReturn(true);

        assertFalse(dispatch.assignNearest(network, 2, "ECONOMY", 1.0).isPresent());
    }

    @Test
    void assignsExistingEligibleDriverWhenEtaIsWithinTariffLimit() {
        RoadNetwork network = network();
        Driver driver = new Driver(4, "test", "car", "plate", 1,
                42.8700, 74.5700, DriverStatus.AVAILABLE);
        when(drivers.availableDrivers()).thenReturn(List.of(driver));
        when(drivers.suitsTariff(4, "ECONOMY")).thenReturn(true);
        when(drivers.reserve(driver)).thenReturn(true);

        assertTrue(dispatch.assignNearest(network, 2, "ECONOMY", 3.0).isPresent());
    }

    private RoadNetwork network() {
        RoadNode a = new RoadNode(1, 42.8700, 74.5700);
        RoadNode b = new RoadNode(2, 42.8790, 74.5700);
        RoadGraph graph = new RoadGraph();
        graph.addNode(a);
        graph.addNode(b);
        graph.addBidirectionalEdge(new RoadEdge(1, 2, 1_000, 30, "residential"));
        return new RoadNetwork(graph, new NodeSpatialIndex(graph.getAllNodes()));
    }
}
