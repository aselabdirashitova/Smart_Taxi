package kg.smarttaxi.backend.driver;

import io.jsonwebtoken.Claims;
import kg.smarttaxi.backend.auth.JwtAuthenticationFilter;
import kg.smarttaxi.backend.auth.JwtService;
import kg.smarttaxi.backend.auth.SecurityConfig;
import kg.smarttaxi.common.driver.DriverMapMarker;
import kg.smarttaxi.common.driver.DriverStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DriverController.class)
@Import({SecurityConfig.class, JwtAuthenticationFilter.class})
class DriverMapSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean JwtService jwt;
    @MockitoBean DriverService drivers;

    @Test
    void passengerReceivesOnlyMinimalMapFields() throws Exception {
        authenticate("PASSENGER");
        when(drivers.getMapMarkers()).thenReturn(List.of(
                new DriverMapMarker(7, 42.87, 74.57, DriverStatus.AVAILABLE)));

        mvc.perform(get("/api/drivers").header("Authorization", "Bearer map-token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(7))
                .andExpect(jsonPath("$[0].latitude").value(42.87))
                .andExpect(jsonPath("$[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$[0].name").doesNotExist())
                .andExpect(jsonPath("$[0].plate").doesNotExist());
    }

    @Test
    void otherRolesAndAnonymousUsersCannotReadPassengerMapFeed() throws Exception {
        for (String role : List.of("DRIVER", "ADMIN")) {
            authenticate(role);
            mvc.perform(get("/api/drivers").header("Authorization", "Bearer map-token"))
                    .andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/drivers")).andExpect(status().isUnauthorized());
        verifyNoInteractions(drivers);
    }

    private void authenticate(String role) {
        Claims claims = mock(Claims.class);
        when(claims.getSubject()).thenReturn("12");
        when(claims.get("role", String.class)).thenReturn(role);
        when(jwt.extractClaims("map-token")).thenReturn(claims);
    }
}
