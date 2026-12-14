package kg.smarttaxi.common.driver;

public record DriverShiftRequest(Boolean online) {
    public DriverShiftRequest {
        if (online == null) throw new IllegalArgumentException("Укажите статус смены");
    }
}
