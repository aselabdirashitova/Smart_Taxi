package kg.smarttaxi.common.geo;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GeoUtilsTest {

    @Test
    void oneDegreeOfLatitudeIsAbout111Km() {
        assertEquals(111_195,
                GeoUtils.distanceMeters(42, 74, 43, 74), 50);
    }

    @Test
    void validatesCoordinates() {
        assertTrue(GeoUtils.isValidCoordinate(42.87, 74.57));
        assertFalse(GeoUtils.isValidCoordinate(91, 0));
        assertFalse(GeoUtils.isValidCoordinate(0, 181));
        assertFalse(GeoUtils.isValidCoordinate(Double.NaN, 0));
    }
}
