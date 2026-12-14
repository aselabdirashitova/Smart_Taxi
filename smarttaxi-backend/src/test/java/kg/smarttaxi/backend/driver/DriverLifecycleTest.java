package kg.smarttaxi.backend.driver;

import kg.smarttaxi.backend.error.ApiException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DriverLifecycleTest {
    @Test void skipsAndTerminalTransitionsAreRejected() {
        for(String state:new String[]{"DRIVER_ASSIGNED","ACCEPTED","ARRIVED","COMPLETED","CANCELLED"})
            assertThrows(ApiException.class,()->DriverOrderService.requireTransition(state,"complete"));
        assertThrows(ApiException.class,()->DriverOrderService.requireTransition("ARRIVED","accept"));
        assertThrows(ApiException.class,()->DriverOrderService.target("delete"));
    }
    @Test void normalLifecycleIsAllowed() {
        DriverOrderService.requireTransition("DRIVER_ASSIGNED","accept");
        DriverOrderService.requireTransition("ACCEPTED","arrive");
        DriverOrderService.requireTransition("ARRIVED","start");
        DriverOrderService.requireTransition("IN_PROGRESS","complete");
    }
}
