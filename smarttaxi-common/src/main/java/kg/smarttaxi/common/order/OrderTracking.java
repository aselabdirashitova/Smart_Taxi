package kg.smarttaxi.common.order;

/**
 * Состояние заказа "в реальном времени".
 * remainingSeconds: -1 when manual driving has no reliable ETA; otherwise сколько осталось до конца текущего этапа
 * (подача / ожидание / поездка), в секундах модельного времени.
 * simulationSpeed: во сколько раз симуляция идёт быстрее реального времени.
 */
public record OrderTracking(
        TaxiOrder order,
        double remainingSeconds,
        double simulationSpeed
) {
}