
package kg.smarttaxi.backend.controller;

import kg.smarttaxi.backend.order.OrderService;
import kg.smarttaxi.common.order.CreateOrderRequest;
import kg.smarttaxi.common.order.OrderTracking;
import kg.smarttaxi.backend.order.OrderHistoryItem;
import kg.smarttaxi.common.order.TaxiOrder;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TaxiOrder createOrder(
            @RequestBody CreateOrderRequest request,
            Authentication authentication
    ) {
        return orderService.create(request, getPassengerId(authentication));
    }
    @GetMapping("/history")
    public java.util.List<OrderHistoryItem> getHistory(
            Authentication authentication
    ) {
        return orderService.getHistory(getPassengerId(authentication));
    }
    @GetMapping("/{id}")
    public TaxiOrder getOrder(
            @PathVariable("id") Long id,
            Authentication authentication
    ) {
        return orderService.get(id, getPassengerId(authentication));
    }

    @GetMapping("/{id}/tracking")
    public OrderTracking tracking(
            @PathVariable("id") Long id,
            Authentication authentication
    ) {
        return orderService.tracking(id, getPassengerId(authentication));
    }

    @PostMapping("/{id}/cancel")
    public TaxiOrder cancelOrder(
            @PathVariable("id") Long id,
            Authentication authentication
    ) {
        return orderService.cancel(id, getPassengerId(authentication));
    }

    private Long getPassengerId(Authentication authentication) {
        return Long.parseLong(authentication.getName());
    }
}
