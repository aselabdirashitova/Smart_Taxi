package kg.smarttaxi.common.driver;

/** GPS must come from a receiver; map clicks and typed coordinates use MANUAL. */
public record DriverLocationRequest(Double latitude, Double longitude, String source) {
    public DriverLocationRequest(double latitude,double longitude,String source) {
        this(Double.valueOf(latitude),Double.valueOf(longitude),source);
    }
    public void validate() {
        if (latitude == null || longitude == null || !Double.isFinite(latitude) || !Double.isFinite(longitude)
                || latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("Некорректные координаты");
        }
        if (!"GPS".equals(source) && !"MANUAL".equals(source)) {
            throw new IllegalArgumentException("Источник координат должен быть GPS или MANUAL");
        }
    }
}
