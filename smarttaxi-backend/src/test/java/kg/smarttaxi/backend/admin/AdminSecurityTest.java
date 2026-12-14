package kg.smarttaxi.backend.admin;

import io.jsonwebtoken.Claims;
import kg.smarttaxi.backend.admin.dto.AdminDriverResponse;
import kg.smarttaxi.backend.auth.JwtAuthenticationFilter;
import kg.smarttaxi.backend.auth.JwtService;
import kg.smarttaxi.backend.auth.SecurityConfig;
import kg.smarttaxi.backend.traffic.TrafficController;
import kg.smarttaxi.backend.traffic.TrafficScenario;
import kg.smarttaxi.backend.traffic.TrafficService;
import kg.smarttaxi.backend.map.RoadNetworkProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({AdminDriverController.class, AdminDashboardController.class, TrafficController.class})
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class AdminSecurityTest {
    private static final String TOKEN = "valid-admin-test-token";
    private static final String DRIVERS = "/api/admin/drivers";
    private static final String CREATE_BODY = """
            {
              "fullName":"Test Admin Driver",
              "phone":"+996700000001",
              "password":"test-password-only",
              "brand":"Test",
              "model":"Car",
              "color":"white",
              "plateNumber":"TEST-ADMIN-1",
              "vehicleClass":"ECONOMY",
              "fuelConsumption":8.0
            }
            """;

    @Autowired MockMvc mvc;
    @MockitoBean JwtService jwtService;
    @MockitoBean AdminDriverService adminDriverService;
    @MockitoBean AdminDashboardService adminDashboardService;
    @MockitoBean TrafficService trafficService;
    @MockitoBean RoadNetworkProvider roadNetworkProvider;

    @Test
    void adminCanUseExistingListAndCreateRoutesWithCompatibleDtos() throws Exception {
        authenticateAs("ADMIN");
        when(adminDriverService.getDrivers()).thenReturn(List.of(driver()));
        when(adminDriverService.createDriver(any())).thenReturn(driver());
        when(adminDashboardService.summary()).thenReturn(new kg.smarttaxi.common.admin.AdminDashboardSummary(
                2, 1, 1, 3, 1, 1, 0, 0, null, false, "unavailable in test"
        ));

        mvc.perform(get(DRIVERS).header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(11))
                .andExpect(jsonPath("$[0].driverProfileId").value(21))
                .andExpect(jsonPath("$[0].fullName").value("Test Driver"));

        mvc.perform(post(DRIVERS)
                        .header("Authorization", bearer())
                        .contentType("application/json")
                        .content(CREATE_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(11))
                .andExpect(jsonPath("$.plateNumber").value("TEST-ADMIN-1"));

        mvc.perform(get("/api/admin/dashboard/summary")
                        .header("Authorization", bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passengers").value(2))
                .andExpect(jsonPath("$.activeDrivers").value(1))
                .andExpect(jsonPath("$.revenueAvailable").value(false));

        when(trafficService.setScenario(TrafficScenario.MORNING_PEAK)).thenReturn(TrafficScenario.MORNING_PEAK);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/traffic/scenario")
                        .header("Authorization", bearer()).contentType("application/json")
                        .content("{\"scenario\":\"MORNING_PEAK\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scenario").value("MORNING_PEAK"));

        verify(adminDriverService).getDrivers();
        verify(adminDriverService).createDriver(any());
    }

    @Test
    void passengerAndDriverCannotUseAnyAdminRoute() throws Exception {
        for (String role : List.of("PASSENGER", "DRIVER")) {
            authenticateAs(role);
            mvc.perform(get(DRIVERS).header("Authorization", bearer()))
                    .andExpect(status().isForbidden());
            mvc.perform(post(DRIVERS)
                            .header("Authorization", bearer())
                            .contentType("application/json")
                            .content(CREATE_BODY))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/passengers")
                            .header("Authorization", bearer()))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/admin/dashboard/summary")
                            .header("Authorization", bearer()))
                    .andExpect(status().isForbidden());
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/traffic/scenario")
                            .header("Authorization",bearer()).contentType("application/json")
                            .content("{\"scenario\":\"HEAVY_TRAFFIC\"}"))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(adminDriverService);
        verifyNoInteractions(adminDashboardService);
    }

    @Test
    void anonymousRequestsCannotUseExistingOrFutureAdminRoutes() throws Exception {
        mvc.perform(get(DRIVERS)).andExpect(status().isUnauthorized());
        mvc.perform(post(DRIVERS)
                        .contentType("application/json")
                        .content(CREATE_BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/passengers"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/dashboard/summary"))
                .andExpect(status().isUnauthorized());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/admin/traffic/scenario")
                        .contentType("application/json").content("{\"scenario\":\"HEAVY_TRAFFIC\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(adminDriverService);
        verifyNoInteractions(adminDashboardService);
    }

    private void authenticateAs(String role) {
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("11");
        when(claims.get("role", String.class)).thenReturn(role);
        when(jwtService.extractClaims(TOKEN)).thenReturn(claims);
    }

    private String bearer() {
        return "Bearer " + TOKEN;
    }

    private AdminDriverResponse driver() {
        return new AdminDriverResponse(
                11L, 21L, "Test Driver", "+996700000001", "OFFLINE",
                new BigDecimal("5.00"), 0, "Test", "Car", "white",
                "TEST-ADMIN-1", "ECONOMY", new BigDecimal("8.00"), null
        );
    }
}
