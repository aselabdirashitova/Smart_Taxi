package kg.smarttaxi.backend.driver;

import kg.smarttaxi.common.driver.*;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/driver/me")
public class DriverAccountController {
    private final DriverAccountService accounts;
    private final DriverOrderService orders;
    public DriverAccountController(DriverAccountService accounts,DriverOrderService orders) {
        this.accounts=accounts; this.orders=orders;
    }
    private long user(Authentication auth) { return Long.parseLong(auth.getName()); }
    @GetMapping public DriverProfile profile(Authentication auth) { return accounts.profile(user(auth)); }
    @PutMapping("/shift") public DriverProfile shift(Authentication auth,@RequestBody DriverShiftRequest request) {
        return accounts.shift(user(auth),request.online());
    }
    @PostMapping("/location") public ResponseEntity<Void> location(Authentication auth,@RequestBody DriverLocationRequest request) {
        accounts.location(user(auth),request); return ResponseEntity.noContent().build();
    }
    @GetMapping("/order") public ResponseEntity<DriverOrder> current(Authentication auth) {
        DriverOrder order=orders.current(user(auth));
        return order==null ? ResponseEntity.noContent().build() : ResponseEntity.ok(order);
    }
    @PostMapping("/orders/{id}/{action}") public DriverOrder action(Authentication auth,@PathVariable long id,@PathVariable String action) {
        return orders.action(user(auth),id,action);
    }
}
