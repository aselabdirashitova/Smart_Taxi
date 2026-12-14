package kg.smarttaxi.driver.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import kg.smarttaxi.common.driver.*;
import kg.smarttaxi.driver.auth.DriverSession;
import org.junit.jupiter.api.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class DriverApiClientTest {
    HttpServer server;
    DriverApiClient client;
    AtomicReference<String> authorization=new AtomicReference<>();
    AtomicReference<String> body=new AtomicReference<>();
    AtomicReference<String> requestUri=new AtomicReference<>();
    @BeforeEach void setup() throws Exception {
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        client=new DriverApiClient("http://127.0.0.1:"+server.getAddress().getPort());
        DriverSession.start("memory-only-test-token",42,"Driver","+996000000000","DRIVER");
    }
    void response(String path,int status,String json) {
        server.createContext(path,exchange -> {
            requestUri.set(exchange.getRequestURI().toString());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            byte[] bytes=json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(status,status==204?-1:bytes.length);
            if(status!=204) exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }
    @AfterEach void cleanup() { if(server!=null) server.stop(0); DriverSession.clear(); }
    @Test void profileDeserializesSharedDtoAndUsesBearer() throws Exception {
        var expected=new DriverProfile(7,42,"Real Driver","+996000000000","Toyota","Prius","123",
                DriverStatus.AVAILABLE,new java.math.BigDecimal("4.9"),12,2,new java.math.BigDecimal("240"),42.87,74.57,false);
        response("/api/driver/me",200,new ObjectMapper().writeValueAsString(expected));
        assertEquals(expected,client.profile().get(5,TimeUnit.SECONDS));
        assertEquals("Bearer memory-only-test-token",authorization.get());
    }
    @Test void noAssignmentIsAnEmptyResponse() throws Exception {
        response("/api/driver/me/order",204,"");
        assertNull(client.order().get(5,TimeUnit.SECONDS));
    }
    @Test void locationRetainsSourceAndCoordinates() throws Exception {
        response("/api/driver/me/location",204,"");
        var fix=new DriverLocationRequest(42.87,74.57,"GPS");
        client.location(fix).get(5,TimeUnit.SECONDS);
        assertEquals(fix,new ObjectMapper().readValue(body.get(),DriverLocationRequest.class));
    }
    @Test void unauthorizedAndConflictRemainDistinguishable() throws Exception {
        response("/api/driver/me",401,"{}");
        var error=assertThrows(ExecutionException.class,()->client.profile().get(5,TimeUnit.SECONDS));
        assertEquals(401,((DriverApiClient.ApiFailure)error.getCause()).status());
        assertTrue(error.getCause().getMessage().contains("Сессия"));
    }
    @Test void businessErrorMessageReachesTheUser() throws Exception {
        response("/api/driver/me/shift",409,"{\"message\":\"Сначала завершите заказ\"}");
        var error=assertThrows(ExecutionException.class,()->client.shift(false).get(5,TimeUnit.SECONDS));
        assertEquals(409,((DriverApiClient.ApiFailure)error.getCause()).status());
        assertEquals("Сначала завершите заказ",error.getCause().getMessage());
    }
    @Test void logoutPreventsFurtherAuthorizedRequests() {
        DriverSession.clear();
        var error=assertThrows(ExecutionException.class,()->client.profile().get(5,TimeUnit.SECONDS));
        assertEquals(401,((DriverApiClient.ApiFailure)error.getCause()).status());
        assertNull(authorization.get());
    }
    @Test void disconnectedServerDoesNotReturnDemoData() {
        server.start(); server.stop(0);
        assertThrows(ExecutionException.class,()->client.profile().get(5,TimeUnit.SECONDS));
    }
    @Test void inProgressRouteStartsAtCurrentDriverPositionAndEndsAtDestination() throws Exception {
        response("/api/routing/route",200,"""
                {"nodes":[{"id":1,"latitude":42.87,"longitude":74.57}],
                 "totalDistanceMeters":1500,"estimatedTimeSeconds":240}
                """);
        var profile=new DriverProfile(7,42,"Driver","phone","Toyota","Prius","plate",
                DriverStatus.BUSY,new java.math.BigDecimal("5"),0,0,
                java.math.BigDecimal.ZERO,42.871,74.571,true);
        var order=new DriverOrder(55,"IN_PROGRESS","Passenger","phone","A","B",
                42.860,74.560,42.880,74.580,new java.math.BigDecimal("3"),8,
                new java.math.BigDecimal("200"));
        var route=client.route(profile,order).get(5,TimeUnit.SECONDS);
        assertEquals(1500,route.distanceMeters());
        assertEquals(240,route.estimatedTimeSeconds());
        assertTrue(requestUri.get().contains("startLat=42.8710000"));
        assertTrue(requestUri.get().contains("startLon=74.5710000"));
        assertTrue(requestUri.get().contains("endLat=42.8800000"));
        assertTrue(requestUri.get().contains("endLon=74.5800000"));
    }
}
