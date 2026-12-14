package kg.smarttaxi.driver.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import kg.smarttaxi.common.driver.*;
import kg.smarttaxi.driver.auth.DriverSession;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public class DriverApiClient {
    public record RoutePlan(java.util.List<kg.smarttaxi.map.TaxiMapCanvas.MapPoint> points,
                            double distanceMeters, double estimatedTimeSeconds) { }
    public static final String BASE_URL = System.getProperty("smarttaxi.api",
            System.getenv().getOrDefault("SMARTTAXI_API","http://localhost:8080")).replaceAll("/+$","");
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final String baseUrl;
    public DriverApiClient() { this(BASE_URL); }
    public DriverApiClient(String baseUrl) { this.baseUrl=baseUrl.replaceAll("/+$",""); }
    private final ObjectMapper json = new ObjectMapper();

    public CompletableFuture<DriverProfile> profile() { return request("GET","",null,DriverProfile.class); }
    public CompletableFuture<DriverOrder> order() { return request("GET","/order",null,DriverOrder.class); }
    public CompletableFuture<DriverProfile> shift(boolean online) {
        return request("PUT","/shift",new DriverShiftRequest(online),DriverProfile.class);
    }
    public CompletableFuture<Void> location(DriverLocationRequest fix) {
        fix.validate(); return request("POST","/location",fix,Void.class);
    }
    public CompletableFuture<DriverOrder> action(long id,String action) {
        return request("POST","/orders/"+id+"/"+action,null,DriverOrder.class);
    }
    public CompletableFuture<RoutePlan> route(DriverProfile profile,DriverOrder order) {
        boolean riding="IN_PROGRESS".equals(order.status());
        double lat=profile.latitude()==null?order.pickupLat():profile.latitude();
        double lon=profile.longitude()==null?order.pickupLon():profile.longitude();
        String query=String.format(java.util.Locale.US,
                "/api/routing/route?startLat=%.7f&startLon=%.7f&endLat=%.7f&endLon=%.7f",lat,lon,
                riding?order.destinationLat():order.pickupLat(),riding?order.destinationLon():order.pickupLon());
        return request("GET",query,null,com.fasterxml.jackson.databind.JsonNode.class).thenApply(data -> {
            java.util.List<kg.smarttaxi.map.TaxiMapCanvas.MapPoint> points=new java.util.ArrayList<>();
            for(var node:data.path("nodes")) points.add(new kg.smarttaxi.map.TaxiMapCanvas.MapPoint(node.path("latitude").asDouble(),node.path("longitude").asDouble()));
            return new RoutePlan(java.util.List.copyOf(points),
                    data.path("totalDistanceMeters").asDouble(),
                    data.path("estimatedTimeSeconds").asDouble());
        });
    }
    private <T> CompletableFuture<T> request(String method,String path,Object body,Class<T> type) {
        try {
            String token=DriverSession.getToken();
            if(token==null) return CompletableFuture.failedFuture(new ApiFailure(401,"Войдите в аккаунт"));
            HttpRequest request=HttpRequest.newBuilder(URI.create(baseUrl+(path.startsWith("/api/")?path:"/api/driver/me"+path)))
                    .timeout(Duration.ofSeconds(12)).header("Authorization","Bearer "+token)
                    .header("Content-Type","application/json")
                    .method(method,body==null ? HttpRequest.BodyPublishers.noBody():
                            HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
            return http.sendAsync(request,HttpResponse.BodyHandlers.ofString()).thenApply(response -> {
                int code=response.statusCode();
                if(code<200 || code>=300) {
                    String message="Ошибка сервера: HTTP "+code;
                    try { message=json.readTree(response.body()).path("message").asText(message); }
                    catch(Exception ignored) { }
                    if(code==401) message="Сессия истекла. Войдите снова";
                    if(code==403) message="Нет доступа к кабинету водителя";
                    throw new ApiFailure(code,message);
                }
                if(code==204 || type==Void.class) return null;
                try { return json.readValue(response.body(),type); }
                catch(Exception e) { throw new ApiFailure(502,"Некорректный ответ сервера"); }
            });
        } catch(Exception e) { return CompletableFuture.failedFuture(e); }
    }
    public static final class ApiFailure extends RuntimeException {
        private final int status;
        public ApiFailure(int status,String message) { super(message); this.status=status; }
        public int status() { return status; }
    }
}
