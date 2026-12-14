package kg.smarttaxi.backend.geo;

import kg.smarttaxi.common.geo.GeocodedAddress;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GeocodingController {
    private final GeocodingService geocoding;

    public GeocodingController(GeocodingService geocoding) {
        this.geocoding = geocoding;
    }

    @GetMapping("/api/geocoding/reverse")
    public GeocodedAddress reverse(@RequestParam double lat, @RequestParam double lon) {
        return geocoding.reverse(lat, lon);
    }

    @GetMapping("/api/geocoding/search")
    public GeocodedAddress search(@RequestParam String q) {
        return geocoding.search(q);
    }
}
