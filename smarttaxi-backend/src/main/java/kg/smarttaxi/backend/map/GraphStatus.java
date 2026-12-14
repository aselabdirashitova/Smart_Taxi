package kg.smarttaxi.backend.map;

/** state: NOT_STARTED | LOADING | READY | FAILED */
public record GraphStatus(
        String state,
        int nodes,
        int edges,
        String error
) {
}
