package kg.smarttaxi.backend.traffic;

import kg.smarttaxi.backend.map.RoadNetworkProvider;
import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.traffic.TrafficEventRequest;
import kg.smarttaxi.common.traffic.TrafficEventHistory;
import kg.smarttaxi.common.traffic.TrafficEventView;
import kg.smarttaxi.common.traffic.TrafficSegment;
import kg.smarttaxi.common.traffic.TrafficSummary;
import kg.smarttaxi.common.traffic.TrafficSimulationRun;
import kg.smarttaxi.common.driver.DriverMapMarker;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class TrafficController {
    private final TrafficService traffic;
    private final RoadNetworkProvider network;

    public TrafficController(TrafficService traffic, RoadNetworkProvider network) {
        this.traffic = traffic;
        this.network = network;
    }

    /** Public map feed contains road geometry and congestion only. */
    @GetMapping("/api/traffic/map")
    public List<TrafficSegment> map(@RequestParam double south, @RequestParam double west,
                                    @RequestParam double north, @RequestParam double east,
                                    @RequestParam(defaultValue = "4000") int limit,
                                    @RequestParam(defaultValue = "19") int zoom) {
        return traffic.map(network.getNetwork().graph(), south, west, north, east, limit, zoom);
    }

    @GetMapping(AdminApiPaths.TRAFFIC + "/summary")
    public TrafficSummary summary() { return traffic.summary(network.getNetwork().graph()); }

    @GetMapping(AdminApiPaths.TRAFFIC + "/segments")
    public List<TrafficSegment> adminSegments(
            @RequestParam(defaultValue = "42.80") double south, @RequestParam(defaultValue = "74.45") double west,
            @RequestParam(defaultValue = "42.93") double north, @RequestParam(defaultValue = "74.74") double east,
            @RequestParam(defaultValue = "2000") int limit, @RequestParam(defaultValue = "14") int zoom) {
        return traffic.map(network.getNetwork().graph(), south, west, north, east,
                Math.min(limit, 5000), zoom);
    }

    @GetMapping(AdminApiPaths.TRAFFIC + "/events")
    public List<TrafficEventView> events() { return traffic.events(); }

    @GetMapping(AdminApiPaths.TRAFFIC + "/events/{id}/history")
    public List<TrafficEventHistory> history(@PathVariable long id) { return traffic.history(id); }

    @GetMapping(AdminApiPaths.TRAFFIC + "/simulations")
    public List<TrafficSimulationRun> simulations() { return traffic.simulations(); }

    @GetMapping(AdminApiPaths.TRAFFIC + "/simulations/{id}/vehicles")
    public List<DriverMapMarker> simulationVehicles(@PathVariable long id) { return traffic.simulationVehicles(id); }

    @PostMapping(AdminApiPaths.TRAFFIC + "/events")
    public TrafficEventView create(@RequestBody TrafficEventRequest request, Authentication auth) {
        return traffic.create(request, actorId(auth));
    }

    @PutMapping(AdminApiPaths.TRAFFIC + "/events/{id}")
    public TrafficEventView update(@PathVariable long id, @RequestBody TrafficEventRequest request,
                                   Authentication auth) {
        return traffic.update(id, request, actorId(auth));
    }

    @PatchMapping(AdminApiPaths.TRAFFIC + "/events/{id}/enabled")
    public TrafficEventView setEnabled(@PathVariable long id, @RequestBody EnabledRequest request,
                                       Authentication auth) {
        return traffic.setEnabled(id, request.enabled(), actorId(auth));
    }

    @PutMapping(AdminApiPaths.TRAFFIC + "/scenario")
    public ScenarioResponse setScenario(@RequestBody ScenarioRequest request) {
        TrafficScenario value;
        try { value = TrafficScenario.valueOf(request.scenario()); }
        catch (Exception e) { throw new kg.smarttaxi.backend.error.ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "Неизвестный сценарий трафика."); }
        return new ScenarioResponse(traffic.setScenario(value).name());
    }

    private static long actorId(Authentication auth) {
        if (auth == null || auth.getPrincipal() == null) throw new IllegalArgumentException("Неизвестный ADMIN");
        try { return Long.parseLong(auth.getPrincipal().toString()); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Не удалось определить ADMIN"); }
    }

    public record EnabledRequest(boolean enabled) { }
    public record ScenarioRequest(String scenario) { }
    public record ScenarioResponse(String scenario) { }
}
