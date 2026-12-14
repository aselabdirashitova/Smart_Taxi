package kg.smarttaxi.admin.traffic;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.admin.auth.AdminSession;
import kg.smarttaxi.common.admin.AdminApiPaths;
import kg.smarttaxi.common.traffic.TrafficEventRequest;
import kg.smarttaxi.common.traffic.TrafficEventHistory;
import kg.smarttaxi.common.traffic.TrafficEventView;
import kg.smarttaxi.common.traffic.TrafficSegment;
import kg.smarttaxi.common.traffic.TrafficSummary;
import kg.smarttaxi.common.traffic.TrafficSimulationRun;
import kg.smarttaxi.common.driver.DriverMapMarker;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

public final class AdminTrafficApiClient {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String base = System.getProperty("smarttaxi.api", System.getenv().getOrDefault("SMARTTAXI_API", "http://localhost:8080"));

    public TrafficSummary summary() throws Exception { return mapper.readValue(send("GET", AdminApiPaths.TRAFFIC + "/summary", null, true), TrafficSummary.class); }
    public List<TrafficEventView> events() throws Exception { return Arrays.asList(mapper.readValue(send("GET", AdminApiPaths.TRAFFIC + "/events", null, true), TrafficEventView[].class)); }
    public List<TrafficSegment> segments() throws Exception { return Arrays.asList(mapper.readValue(send("GET", AdminApiPaths.TRAFFIC + "/segments", null, true), TrafficSegment[].class)); }
    public List<TrafficSimulationRun> simulations() throws Exception { return Arrays.asList(mapper.readValue(send("GET", AdminApiPaths.TRAFFIC + "/simulations", null, true), TrafficSimulationRun[].class)); }
    public List<DriverMapMarker> simulationVehicles(long id) throws Exception { return Arrays.asList(mapper.readValue(send("GET", AdminApiPaths.TRAFFIC + "/simulations/" + id + "/vehicles", null, true), DriverMapMarker[].class)); }
    public TrafficEventView create(TrafficEventRequest body) throws Exception { return mapper.readValue(send("POST", AdminApiPaths.TRAFFIC + "/events", mapper.writeValueAsString(body), true), TrafficEventView.class); }
    public TrafficEventView update(long id, TrafficEventRequest body) throws Exception { return mapper.readValue(send("PUT", AdminApiPaths.TRAFFIC + "/events/" + id, mapper.writeValueAsString(body), true), TrafficEventView.class); }
    public List<TrafficEventHistory> history(long id) throws Exception { return Arrays.asList(mapper.readValue(send("GET", AdminApiPaths.TRAFFIC + "/events/" + id + "/history", null, true), TrafficEventHistory[].class)); }
    public TrafficEventView enable(long id, boolean enabled) throws Exception { return mapper.readValue(send("PATCH", AdminApiPaths.TRAFFIC + "/events/" + id + "/enabled", "{\"enabled\":" + enabled + "}", true), TrafficEventView.class); }
    public void scenario(String value) throws Exception { send("PUT", AdminApiPaths.TRAFFIC + "/scenario", "{\"scenario\":\"" + value + "\"}", true); }

    private String send(String method, String path, String body, boolean auth) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder().uri(URI.create(base + path)).timeout(Duration.ofSeconds(18));
        if (auth) builder.header("Authorization", "Bearer " + AdminSession.getToken());
        if (body != null) builder.header("Content-Type", "application/json");
        switch (method) {
            case "GET" -> builder.GET();
            case "POST" -> builder.POST(HttpRequest.BodyPublishers.ofString(body));
            case "PUT" -> builder.PUT(HttpRequest.BodyPublishers.ofString(body));
            case "PATCH" -> builder.method("PATCH", HttpRequest.BodyPublishers.ofString(body));
            default -> throw new IllegalArgumentException("Unsupported method");
        }
        HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            String message = "HTTP " + response.statusCode();
            try {
                JsonNode error = mapper.readTree(response.body());
                if (error.hasNonNull("message")) message = error.get("message").asText();
                else if (error.hasNonNull("error")) message = error.get("error").asText();
            } catch (Exception ignored) { }
            throw new IllegalStateException(message);
        }
        return response.body();
    }
}
