package kg.smarttaxi.common.driver;

/** Minimal public map representation; contains no name, phone or vehicle plate. */
public record DriverMapMarker(long id, double latitude, double longitude, DriverStatus status) { }
