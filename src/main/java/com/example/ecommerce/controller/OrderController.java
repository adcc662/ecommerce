package com.example.ecommerce.controller;

import com.example.ecommerce.models.dto.request.OrderRequest;
import com.example.ecommerce.models.dto.response.OrderResponse;
import com.example.ecommerce.service.OrderService;
import com.example.ecommerce.util.Paging;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody OrderRequest request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Authentication authentication) {
        String userEmail = authentication.getName();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(orderService.createOrder(request, userEmail, idempotencyKey));
    }

    @GetMapping("/{id}")
    public ResponseEntity<OrderResponse> getOrderById(@PathVariable Long id, Authentication authentication) {
        String userEmail = authentication.getName();
        return ResponseEntity.ok(orderService.getOrderById(id, userEmail));
    }

    /** The newest 100 orders as an array or, with paginated=true, any page of them. */
    @GetMapping("/my-orders")
    public ResponseEntity<?> getMyOrders(
            @RequestParam(defaultValue = "false") boolean paginated,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            Authentication authentication) {
        String userEmail = authentication.getName();
        if (paginated) {
            return ResponseEntity.ok(orderService.getUserOrders(userEmail, page, size));
        }
        return ResponseEntity.ok(orderService.getUserOrders(userEmail, 0, Paging.MAX_PAGE_SIZE).getContent());
    }

    /** Cancels the caller's unpaid order and returns its stock; 409 once the order is paid. */
    @PostMapping("/{id}/cancel")
    public ResponseEntity<OrderResponse> cancelMyOrder(@PathVariable Long id, Authentication authentication) {
        return ResponseEntity.ok(orderService.cancelMyOrder(id, authentication.getName()));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<OrderResponse> updateOrderStatus(
            @PathVariable Long id,
            @RequestParam String status) {
        return ResponseEntity.ok(orderService.updateOrderStatus(id, status));
    }
}
