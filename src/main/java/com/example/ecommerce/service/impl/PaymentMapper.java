package com.example.ecommerce.service.impl;

import com.example.ecommerce.models.dto.response.PaymentResponse;
import com.example.ecommerce.models.entity.Payment;

final class PaymentMapper {

    private PaymentMapper() {
    }

    static PaymentResponse toResponse(Payment payment) {
        return PaymentResponse.builder()
                .id(payment.getId())
                .orderId(payment.getOrder().getId())
                .paymentMethod(payment.getPaymentMethod().getMethodName())
                .transactionId(payment.getTransactionId())
                .status(payment.getPaymentStatus())
                .amount(payment.getAmount())
                .currency(payment.getCurrency())
                .paymentDate(payment.getPaymentDate())
                .build();
    }
}
