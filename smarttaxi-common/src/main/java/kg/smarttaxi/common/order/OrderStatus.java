package kg.smarttaxi.common.order;

public enum OrderStatus {
    DRIVER_ASSIGNED,   // водитель назначен и едет к клиенту
    DRIVER_ARRIVED,    // водитель на месте, ждёт клиента
    IN_PROGRESS,       // поездка идёт
    COMPLETED,         // поездка завершена
    NO_DRIVERS,        // свободных водителей не нашлось
    CANCELLED          // заказ отменён
}