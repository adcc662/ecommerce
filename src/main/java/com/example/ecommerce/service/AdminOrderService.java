package com.example.ecommerce.service;

import com.example.ecommerce.models.dto.response.AdminOrderResponse;
import com.example.ecommerce.models.dto.response.AdminPaymentResponse;
import com.example.ecommerce.models.enums.OrderStatus;
import com.example.ecommerce.models.enums.PaymentStatus;
import org.springframework.data.domain.Page;

/** Lets admins find the orders and payments they have to process. */
public interface AdminOrderService {

    /** Orders of every customer, newest first; a null status lists them all. */
    Page<AdminOrderResponse> getOrders(OrderStatus status, int page, int size);

    AdminOrderResponse getOrder(Long id);

    /** Payments of every customer, newest first; a null status lists them all. */
    Page<AdminPaymentResponse> getPayments(PaymentStatus status, int page, int size);
}
