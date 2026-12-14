package kg.smarttaxi.backend.map;

public interface RoadNetworkProvider {

    /**
     * Возвращает готовую дорожную сеть или бросает ApiException (503),
     * если она ещё загружается / не загрузилась.
     */
    RoadNetwork getNetwork();
}
