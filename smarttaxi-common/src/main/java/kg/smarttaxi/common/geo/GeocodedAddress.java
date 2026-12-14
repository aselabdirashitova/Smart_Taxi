package kg.smarttaxi.common.geo;

/** A real address returned by the configured geocoder. */
public record GeocodedAddress(
        String displayName,
        double latitude,
        double longitude,
        String attribution
) { }
