package com.example.ecommerce.service.impl;

import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.response.AdminOrderResponse;
import com.example.ecommerce.models.dto.response.AdminPaymentResponse;
import com.example.ecommerce.models.dto.response.CustomerResponse;
import com.example.ecommerce.models.entity.Order;
import com.example.ecommerce.models.entity.OrderItem;
import com.example.ecommerce.models.entity.Payment;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.models.enums.OrderStatus;
import com.example.ecommerce.models.enums.PaymentStatus;
import com.example.ecommerce.repository.OrderItemRepository;
import com.example.ecommerce.repository.OrderRepository;
import com.example.ecommerce.repository.PaymentRepository;
import com.example.ecommerce.service.AdminOrderService;
import com.example.ecommerce.util.Paging;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminOrderServiceImpl implements AdminOrderService {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;
    private final PaymentRepository paymentRepository;

    @Override
    public Page<AdminOrderResponse> getOrders(OrderStatus status, int page, int size) {
        Pageable newestFirst = Paging.newestFirst(page, size, "createdAt");
        Page<Order> orders = status == null
                ? orderRepository.findAll(newestFirst)
                : orderRepository.findByOrderStatus(status, newestFirst);
        List<Long> ids = orders.map(Order::getId).toList();
        Map<Long, List<OrderItem>> items = orderItemRepository.findByOrderIdIn(ids).stream()
                .collect(Collectors.groupingBy(item -> item.getOrder().getId()));
        Map<Long, List<Payment>> payments = paymentRepository.findByOrderIdIn(ids).stream()
                .collect(Collectors.groupingBy(payment -> payment.getOrder().getId()));
        return orders.map(order -> toResponse(order,
                items.getOrDefault(order.getId(), List.of()),
                payments.getOrDefault(order.getId(), List.of())));
    }

    @Override
    public AdminOrderResponse getOrder(Long id) {
        Order order = orderRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return toResponse(order, orderItemRepository.findByOrderId(id), paymentRepository.findByOrderId(id));
    }

    @Override
    public Page<AdminPaymentResponse> getPayments(PaymentStatus status, int page, int size) {
        Pageable newestFirst = Paging.newestFirst(page, size, "paymentDate");
        Page<Payment> payments = status == null
                ? paymentRepository.findAll(newestFirst)
                : paymentRepository.findByPaymentStatus(status, newestFirst);
        return payments.map(payment -> new AdminPaymentResponse(PaymentMapper.toResponse(payment),
                payment.getOrder().getOrderNumber(), payment.getOrder().getUser().getEmail()));
    }

    private static AdminOrderResponse toResponse(Order order, List<OrderItem> items, List<Payment> payments) {
        User customer = order.getUser();
        return new AdminOrderResponse(OrderMapper.toResponse(order, items),
                new CustomerResponse(customer.getId(), customer.getEmail(), customer.getFirstName(),
                        customer.getLastName(), customer.getPhone()),
                payments.stream().map(PaymentMapper::toResponse).toList());
    }
}
