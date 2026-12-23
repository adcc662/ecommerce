package com.example.ecommerce.service.impl;

import com.example.ecommerce.models.dto.response.OrderAddressResponse;
import com.example.ecommerce.models.dto.response.OrderItemResponse;
import com.example.ecommerce.models.dto.response.OrderResponse;
import com.example.ecommerce.models.entity.Order;
import com.example.ecommerce.models.entity.OrderAddress;
import com.example.ecommerce.models.entity.OrderItem;

import java.util.List;

/** Shows an order from its own copies of addresses and product data, never from the current ones. */
final class OrderMapper {

    private OrderMapper() {
    }

    static OrderResponse toResponse(Order order, List<OrderItem> items) {
        return OrderResponse.builder()
                .id(order.getId())
                .orderNumber(order.getOrderNumber())
                .orderStatus(order.getOrderStatus())
                .subtotal(order.getSubtotal())
                .taxAmount(order.getTaxAmount())
                .shippingCost(order.getShippingCost())
                .totalAmount(order.getTotalAmount())
                .shippingAddress(toResponse(order.getShipTo()))
                .billingAddress(toResponse(order.getBillTo()))
                .items(items.stream().map(OrderMapper::toResponse).toList())
                .createdAt(order.getCreatedAt())
                .build();
    }

    private static OrderItemResponse toResponse(OrderItem item) {
        return OrderItemResponse.builder()
                .id(item.getId())
                .productId(item.getProduct().getId())
                .productName(item.getProductName())
                .productSku(item.getProductSku())
                .quantity(item.getQuantity())
                .unitPrice(item.getUnitPrice())
                .discountAmount(item.getDiscountAmount())
                .subtotal(item.getSubtotal())
                .build();
    }

    private static OrderAddressResponse toResponse(OrderAddress address) {
        return address == null ? null : OrderAddressResponse.builder()
                .streetAddress(address.getStreetAddress())
                .apartment(address.getApartment())
                .city(address.getCity())
                .stateProvince(address.getStateProvince())
                .postalCode(address.getPostalCode())
                .country(address.getCountry())
                .build();
    }
}
