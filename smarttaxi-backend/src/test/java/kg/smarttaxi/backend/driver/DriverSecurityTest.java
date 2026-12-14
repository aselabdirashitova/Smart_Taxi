package kg.smarttaxi.backend.driver;

import io.jsonwebtoken.Claims;
import kg.smarttaxi.backend.auth.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(DriverAccountController.class)
@Import({SecurityConfig.class,JwtAuthenticationFilter.class})
class DriverSecurityTest {
    @Autowired MockMvc mvc;
    @MockitoBean JwtService jwt;
    @MockitoBean DriverAccountService accounts;
    @MockitoBean DriverOrderService orders;
    private void token(String role) {
        Claims claims=mock(Claims.class);
        when(claims.getSubject()).thenReturn("42");
        when(claims.get("role",String.class)).thenReturn(role);
        when(jwt.extractClaims("valid")).thenReturn(claims);
    }
    @Test void unauthenticatedAndExpiredAreUnauthorized() throws Exception {
        mvc.perform(get("/api/driver/me")).andExpect(status().isUnauthorized());
        when(jwt.extractClaims("expired")).thenThrow(new IllegalArgumentException("expired"));
        mvc.perform(get("/api/driver/me").header("Authorization","Bearer expired")).andExpect(status().isUnauthorized());
        verifyNoInteractions(accounts);
    }
    @Test void passengerCannotUseDriverCommands() throws Exception {
        token("PASSENGER");
        mvc.perform(put("/api/driver/me/shift").header("Authorization","Bearer valid")
                .contentType("application/json").content("{\"online\":true}"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(accounts);
    }
    @Test void driverIdentityComesFromJwt() throws Exception {
        token("DRIVER");
        mvc.perform(get("/api/driver/me/order").header("Authorization","Bearer valid"))
                .andExpect(status().isNoContent());
        verify(orders).current(42);
    }
}
