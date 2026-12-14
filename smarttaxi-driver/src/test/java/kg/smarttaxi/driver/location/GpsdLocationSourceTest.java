package kg.smarttaxi.driver.location;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;

class GpsdLocationSourceTest {
    private final ObjectMapper json=new ObjectMapper();
    private final Instant now=Instant.parse("2026-12-06T00:00:00Z");
    @Test void receiverFixIsMarkedAsGps() throws Exception {
        var fix=GpsdLocationSource.parseFix(json.readTree("{\"class\":\"TPV\",\"mode\":3,\"lat\":42.87,\"lon\":74.57,\"time\":\"2026-12-06T00:00:00Z\"}"),now);
        assertNotNull(fix); assertEquals("GPS",fix.source()); assertEquals(42.87,fix.latitude());
    }
    @Test void noFixAndCachedOldFixAreNotSentAsCurrentLocation() throws Exception {
        assertNull(GpsdLocationSource.parseFix(json.readTree("{\"class\":\"TPV\",\"mode\":1}"),now));
        assertNull(GpsdLocationSource.parseFix(json.readTree("{\"class\":\"TPV\",\"mode\":3,\"lat\":42.87,\"lon\":74.57,\"time\":\"2026-12-05T00:00:00Z\"}"),now));
        assertNull(GpsdLocationSource.parseFix(json.readTree("{\"class\":\"TPV\",\"mode\":3,\"lat\":\"invalid\",\"lon\":74.57}"),now));
    }
}
