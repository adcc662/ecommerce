package com.example.ecommerce.service;

import com.example.ecommerce.models.dto.request.OrderRequest;
import com.example.ecommerce.models.dto.response.OrderResponse;

import java.time.Instant;
import java.util.List;

public interface OrderService {
    /**
     * Places an order and takes its stock.
     *
     * @param idempotencyKey optional; repeating a request with the same key returns the order it created
     */
    OrderResponse createOrder(OrderRequest request, String userEmail, String idempotencyKey);
    OrderResponse getOrderById(Long id, String userEmail);
    List<OrderResponse> getUserOrders(String userEmail);
    OrderResponse updateOrderStatus(Long id, String status);

    /** Cancels the caller's own order while it is still unpaid (PENDING) and returns its stock. */
    OrderResponse cancelMyOrder(Long id, String userEmail);

    /** Cancels the order if it is still unpaid and its time to pay is over; true when cancelled. */
    boolean expireUnpaidOrder(Long id, Instant now);
}
