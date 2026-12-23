package com.example.ecommerce.service.impl;

import com.example.ecommerce.exception.ConflictException;
import com.example.ecommerce.exception.PaymentProviderException;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.request.PaymentRequest;
import com.example.ecommerce.models.dto.response.PaymentMethodResponse;
import com.example.ecommerce.models.dto.response.PaymentResponse;
import com.example.ecommerce.models.entity.Order;
import com.example.ecommerce.models.entity.Payment;
import com.example.ecommerce.models.entity.PaymentMethod;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.models.enums.OrderStatus;
import com.example.ecommerce.models.enums.PaymentStatus;
import com.example.ecommerce.payment.PaymentCharge;
import com.example.ecommerce.payment.PaymentGateway;
import com.example.ecommerce.payment.PaymentInitiation;
import com.example.ecommerce.repository.OrderRepository;
import com.example.ecommerce.repository.PaymentMethodRepository;
import com.example.ecommerce.repository.PaymentRepository;
import com.example.ecommerce.repository.UserRepository;
import com.example.ecommerce.service.PaymentService;
import com.example.ecommerce.service.RefundProcessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PaymentServiceImpl implements PaymentService {

    private static final Set<PaymentStatus> ACTIVE = EnumSet.of(PaymentStatus.PENDING, PaymentStatus.COMPLETED);
    private static final Set<OrderStatus> CLOSED_ORDERS = EnumSet.of(OrderStatus.CANCELLED, OrderStatus.REFUNDED);

    private final PaymentRepository paymentRepository;
    private final PaymentMethodRepository paymentMethodRepository;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final PaymentGateway paymentGateway;
    private final RefundProcessor refundProcessor;
    private final TransactionOperations transactions;

    @Override
    public List<PaymentMethodResponse> getPaymentMethods() {
        return paymentMethodRepository.findByIsActiveTrue().stream()
                .map(method -> new PaymentMethodResponse(method.getId(), method.getMethodName(), method.getIsOffline()))
                .toList();
    }

    /**
     * Starts a payment for the full order total in three steps: commit it as pending, call the provider, and record
     * the answer. The provider works outside any transaction, so a slow one holds no row lock or connection.
     */
    @Override
    @Transactional(propagation = Propagation.NEVER)
    public PaymentResponse createPayment(String userEmail, Long orderId, PaymentRequest request) {
        PaymentCharge charge = transactions.execute(tx -> storePayment(userEmail, orderId, request));
        PaymentInitiation initiation;
        try {
            initiation = paymentGateway.initiate(charge);
        } catch (RuntimeException ex) {
            log.error("Payment {} could not be started", charge.paymentId(), ex);
            transactions.executeWithoutResult(tx -> failPayment(orderId, charge.paymentId()));
            throw new PaymentProviderException("The payment provider is unavailable. Try again later.", ex);
        }
        // Logged before it is stored, so the provider's transaction can be traced even if storing it fails
        log.info("Payment {} started as {}: {}", charge.paymentId(), initiation.transactionId(), initiation.status());
        return sendRefund(transactions.execute(tx -> recordInitiation(orderId, charge.paymentId(), initiation)));
    }

    /** Stores a pending payment. The order row is locked so two concurrent requests cannot both create one. */
    private PaymentCharge storePayment(String userEmail, Long orderId, PaymentRequest request) {
        User user = findUser(userEmail);
        Order order = orderRepository.findByIdAndUserIdForUpdate(orderId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        if (order.getOrderStatus() != OrderStatus.PENDING) {
            throw new ConflictException("Order is not awaiting payment");
        }
        PaymentMethod method = paymentMethodRepository.findById(request.getPaymentMethodId())
                .filter(m -> Boolean.TRUE.equals(m.getIsActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Payment method not found"));
        if (paymentRepository.existsByOrderIdAndPaymentStatusIn(order.getId(), ACTIVE)) {
            throw new ConflictException("Order already has an active payment");
        }

        Payment payment = paymentRepository.save(Payment.builder()
                .order(order)
                .paymentMethod(method)
                .paymentStatus(PaymentStatus.PENDING)
                .amount(order.getTotalAmount())
                .build());
        return new PaymentCharge(payment.getId(), order.getOrderNumber(), method.getMethodName(),
                payment.getAmount(), payment.getCurrency());
    }

    /** The provider took no money. A payment that changed meanwhile keeps its new status. */
    private void failPayment(Long orderId, Long paymentId) {
        findOrderForUpdate(orderId);
        Payment payment = findPayment(paymentId);
        if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
            payment.setPaymentStatus(PaymentStatus.FAILED);
            paymentRepository.save(payment);
        }
    }

    /** Stores what the provider answered. While it worked, the order may have been cancelled or the payment settled. */
    private PaymentResponse recordInitiation(Long orderId, Long paymentId, PaymentInitiation initiation) {
        Order order = findOrderForUpdate(orderId);
        Payment payment = findPayment(paymentId);
        payment.setTransactionId(initiation.transactionId());
        if (payment.getPaymentStatus() == PaymentStatus.PENDING) {
            payment.setPaymentStatus(initiation.status());
            if (initiation.status() == PaymentStatus.COMPLETED) {
                advanceOrder(order);
            }
        } else if (payment.getPaymentStatus() == PaymentStatus.FAILED
                && initiation.status() == PaymentStatus.COMPLETED) {
            // The payment was closed meanwhile, but the provider took the money
            payment.setPaymentStatus(PaymentStatus.REFUND_PENDING);
        }
        return PaymentMapper.toResponse(paymentRepository.save(payment));
    }

    /** Sends the refund if the payment waits for one. Runs after the change that caused it is committed. */
    private PaymentResponse sendRefund(PaymentResponse payment) {
        if (payment.getStatus() != PaymentStatus.REFUND_PENDING) {
            return payment;
        }
        refundProcessor.refundOrder(payment.getOrderId());
        return transactions.execute(tx -> PaymentMapper.toResponse(findPayment(payment.getId())));
    }

    @Override
    public List<PaymentResponse> getPayments(String userEmail, Long orderId) {
        User user = findUser(userEmail);
        Order order = orderRepository.findByIdAndUserId(orderId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return paymentRepository.findByOrderId(order.getId()).stream()
                .map(PaymentMapper::toResponse)
                .toList();
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    public PaymentResponse updatePaymentStatus(Long paymentId, String status) {
        return sendRefund(transactions.execute(tx -> changeStatus(paymentId, status)));
    }

    /**
     * Locks the order before loading the payment, so a status change cannot race
     * an order cancel or another payment update, and keeps the order in step.
     */
    private PaymentResponse changeStatus(Long paymentId, String status) {
        Long orderId = paymentRepository.findOrderIdById(paymentId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
        Order order = findOrderForUpdate(orderId);
        Payment payment = findPayment(paymentId);

        PaymentStatus newStatus;
        try {
            newStatus = PaymentStatus.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Invalid payment status: " + status);
        }
        // Checked before the transition: cancelling already failed the payment, and the caller needs the 409
        OrderStatus orderStatus = order.getOrderStatus();
        if (newStatus == PaymentStatus.COMPLETED && CLOSED_ORDERS.contains(orderStatus)) {
            throw new ConflictException("Order is " + orderStatus + "; its payment cannot be completed");
        }
        PaymentStatus current = payment.getPaymentStatus();
        if (current == null || !current.canTransitionTo(newStatus)) {
            throw new IllegalArgumentException("Invalid payment status transition from " + current + " to " + newStatus);
        }

        if (newStatus == PaymentStatus.REFUNDED) {
            // A payment that already waits for its refund only needs the provider to be asked again
            if (current == PaymentStatus.COMPLETED) {
                refund(order, payment);
            }
            return PaymentMapper.toResponse(payment);
        }
        payment.setPaymentStatus(newStatus);
        if (newStatus == PaymentStatus.COMPLETED) {
            advanceOrder(order);
        }
        return PaymentMapper.toResponse(paymentRepository.save(payment));
    }

    /** Refunding the payment of a delivered order refunds the order; earlier orders are cancelled instead. */
    private void refund(Order order, Payment payment) {
        if (order.getOrderStatus() != OrderStatus.DELIVERED) {
            throw new ConflictException("Only payments of delivered orders can be refunded; cancel the order instead");
        }
        payment.setPaymentStatus(PaymentStatus.REFUND_PENDING);
        paymentRepository.save(payment);
        order.setOrderStatus(OrderStatus.REFUNDED);
        orderRepository.save(order);
    }

    /** A paid order that is still pending moves on to processing. */
    private void advanceOrder(Order order) {
        if (order.getOrderStatus() == OrderStatus.PENDING) {
            order.setOrderStatus(OrderStatus.PROCESSING);
            orderRepository.save(order);
        }
    }

    private Order findOrderForUpdate(Long id) {
        return orderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
    }

    private Payment findPayment(Long id) {
        return paymentRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Payment not found"));
    }

    private User findUser(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
    }
}
