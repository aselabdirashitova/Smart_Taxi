package kg.smarttaxi.backend.geo;

import kg.smarttaxi.backend.error.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GeocodingServiceTest {
    private final GeocodingService service = new GeocodingService(
            "https://example.invalid", "SmartTaxi-test");

    @Test
    void rejectsCoordinatesOutsideWgs84WithoutCallingProvider() {
        ApiException error = assertThrows(ApiException.class,
                () -> service.reverse(91, 74));
        assertEquals(400, error.getStatus().value());
    }

    @Test
    void rejectsEmptyOrUnhelpfullyShortSearchWithoutCallingProvider() {
        assertThrows(ApiException.class, () -> service.search(" "));
        assertThrows(ApiException.class, () -> service.search("A"));
    }
}
