package kg.smarttaxi.common.driver;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DriverLocationRequestTest {
    @Test void rejectsInvalidCoordinatesAndSpoofedSources() {
        for(double lat:new double[]{Double.NaN,Double.POSITIVE_INFINITY,-91,91})
            assertThrows(IllegalArgumentException.class,()->new DriverLocationRequest(lat,74,"GPS").validate());
        assertThrows(IllegalArgumentException.class,()->new DriverLocationRequest(42,181,"GPS").validate());
        assertThrows(IllegalArgumentException.class,()->new DriverLocationRequest(42,74,"SIMULATION").validate());
        assertThrows(IllegalArgumentException.class,()->new DriverLocationRequest(42,74,null).validate());
    }
    @Test void missingCoordinatesCannotBecomeZeroCoordinates() {
        assertThrows(IllegalArgumentException.class,()->new DriverLocationRequest((Double)null,(Double)null,"GPS").validate());
    }
    @Test void acceptsReceiverAndExplicitManualFixes() {
        new DriverLocationRequest(42.87,74.57,"GPS").validate();
        new DriverLocationRequest(-90,180,"MANUAL").validate();
    }
}
