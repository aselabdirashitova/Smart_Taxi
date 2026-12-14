package kg.smarttaxi.backend.driver;

import kg.smarttaxi.backend.map.RoadNetworkProvider;
import kg.smarttaxi.common.routing.RoadNode;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class DriverSimulationLocationTest {
    @Test void simulationFixIsTaggedWithItsOwnRunAndCannotReplaceGpsRow() {
        JdbcTemplate jdbc=mock(JdbcTemplate.class);
        RoadNetworkProvider network=mock(RoadNetworkProvider.class);
        DriverService service=new DriverService(jdbc,network,false);
        service.updatePosition(912,new RoadNode(1,42.87,74.56),42.87,74.56,321L);
        verify(jdbc).update(contains("source, simulation_run_id"),eq(912L),eq(42.87),eq(74.56),eq(321L));
        verifyNoMoreInteractions(jdbc);
    }
}
