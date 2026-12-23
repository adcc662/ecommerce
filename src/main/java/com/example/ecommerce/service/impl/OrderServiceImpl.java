package com.example.ecommerce.service.impl;

import com.example.ecommerce.config.OrderProperties;
import com.example.ecommerce.config.PricingProperties;
import com.example.ecommerce.exception.ConflictException;
import com.example.ecommerce.exception.EmailNotVerifiedException;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.request.OrderRequest;
import com.example.ecommerce.models.dto.response.OrderResponse;
import com.example.ecommerce.models.entity.*;
import com.example.ecommerce.models.enums.OrderStatus;
import com.example.ecommerce.models.enums.PaymentStatus;
import com.example.ecommerce.repository.*;
import com.example.ecommerce.service.OrderService;
import com.example.ecommerce.service.RefundProcessor;
import com.example.ecommerce.util.Paging;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrderServiceImpl implements OrderService {

    private static final int MAX_IDEMPOTENCY_KEY_LENGTH = 100;

    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final ProductRepository productRepository;
    private final AddressRepository addressRepository;
    private final OrderItemRepository orderItemRepository;
    private final PaymentRepository paymentRepository;
    private final ShoppingCartRepository shoppingCartRepository;
    private final PricingProperties pricing;
    private final OrderProperties orderProperties;
    private final RefundProcessor refundProcessor;
    private final TransactionOperations transactions;

    @Override
    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public OrderResponse createOrder(OrderRequest request, String userEmail, String idempotencyKey) {
        if (idempotencyKey != null
                && (idempotencyKey.isBlank() || idempotencyKey.length() > MAX_IDEMPOTENCY_KEY_LENGTH)) {
            throw new IllegalArgumentException(
                    "Idempotency-Key must have 1 to " + MAX_IDEMPOTENCY_KEY_LENGTH + " characters");
        }
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (user.getEmailVerifiedAt() == null) {
            throw new EmailNotVerifiedException("Verify your email before placing an order");
        }

        // One checkout at a time per customer: a retry finds the order the first request created,
        // and parallel requests cannot all pass the limits on unpaid orders
        userRepository.lockForCheckout(user.getId());
        if (idempotencyKey != null) {
            Optional<Order> original = orderRepository.findByUserIdAndIdempotencyKey(user.getId(), idempotencyKey);
            if (original.isPresent()) {
                return repeatCheckout(original.get(), request);
            }
        }

        // Unpaid orders hold stock; capping their number and their units stops one account from emptying the catalog
        if (orderRepository.countByUserIdAndOrderStatus(user.getId(), OrderStatus.PENDING)
                >= orderProperties.maxPendingPerUser()) {
            throw new ConflictException("You have too many unpaid orders. Pay or cancel one before placing another.");
        }

        Address shippingAddress = addressRepository.findByIdAndUserId(request.getShippingAddressId(), user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Shipping address not found"));

        Address billingAddress = addressRepository.findByIdAndUserId(request.getBillingAddressId(), user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Billing address not found"));

        SortedMap<Long, Integer> quantities = quantitiesByProduct(request);
        long units = quantities.values().stream().mapToLong(Integer::longValue).sum();
        if (orderItemRepository.countPendingUnits(user.getId()) + units > orderProperties.maxPendingUnitsPerUser()) {
            throw new ConflictException("Unpaid orders can hold at most " + orderProperties.maxPendingUnitsPerUser()
                    + " units in total. Order fewer units, or pay or cancel another order first.");
        }

        BigDecimal subtotal = BigDecimal.ZERO;

        Order order = Order.builder()
                .user(user)
                .orderNumber(generateOrderNumber())
                .idempotencyKey(idempotencyKey)
                .orderStatus(OrderStatus.PENDING)
                .shippingAddress(shippingAddress)
                .billingAddress(billingAddress)
                .shipTo(OrderAddress.copyOf(shippingAddress))
                .billTo(OrderAddress.copyOf(billingAddress))
                .subtotal(BigDecimal.ZERO)
                .taxAmount(BigDecimal.ZERO)
                .shippingCost(BigDecimal.ZERO)
                .totalAmount(BigDecimal.ZERO)
                .build();

        order = orderRepository.save(order);

        // Products are locked in ascending id order, so concurrent checkouts of the same products cannot deadlock
        for (Map.Entry<Long, Integer> line : quantities.entrySet()) {
            int quantity = line.getValue();
            Product product = productRepository.findByIdForUpdate(line.getKey())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found"));

            if (!Boolean.TRUE.equals(product.getIsActive())) {
                throw new ResourceNotFoundException("Product not found");
            }

            if (product.getStockQuantity() < quantity) {
                throw new IllegalArgumentException("Insufficient stock for product: " + product.getName());
            }

            product.setStockQuantity(product.getStockQuantity() - quantity);
            productRepository.save(product);

            BigDecimal unitPrice = product.getDiscountPrice() != null ? product.getDiscountPrice() : product.getPrice();
            BigDecimal itemSubtotal = unitPrice.multiply(BigDecimal.valueOf(quantity));
            subtotal = subtotal.add(itemSubtotal);

            OrderItem orderItem = OrderItem.builder()
                    .order(order)
                    .product(product)
                    .productName(product.getName())
                    .productSku(product.getSku())
                    .quantity(quantity)
                    .unitPrice(unitPrice)
                    .discountAmount(BigDecimal.ZERO)
                    .subtotal(itemSubtotal)
                    .build();

            orderItemRepository.save(orderItem);
        }

        BigDecimal tax = subtotal.multiply(pricing.taxRate()).setScale(2, RoundingMode.HALF_UP);
        BigDecimal shipping = pricing.shippingFee().setScale(2, RoundingMode.HALF_UP);
        order.setSubtotal(subtotal);
        order.setTaxAmount(tax);
        order.setShippingCost(shipping);
        order.setTotalAmount(subtotal.add(tax).add(shipping));
        orderRepository.save(order);
        shoppingCartRepository.deleteProducts(user.getId(), quantities.keySet());

        return mapToResponse(order);
    }

    /** A retry gets the original order back. The same key with other contents is a mistake of the client. */
    private OrderResponse repeatCheckout(Order original, OrderRequest request) {
        List<OrderItem> items = orderItemRepository.findByOrderId(original.getId());
        Map<Long, Integer> ordered = items.stream()
                .collect(Collectors.toMap(item -> item.getProduct().getId(), OrderItem::getQuantity));
        if (!original.getShippingAddress().getId().equals(request.getShippingAddressId())
                || !original.getBillingAddress().getId().equals(request.getBillingAddressId())
                || !ordered.equals(quantitiesByProduct(request))) {
            throw new ConflictException("Idempotency-Key was already used for a different order");
        }
        return OrderMapper.toResponse(original, items);
    }

    /** One entry per product in ascending id order; repeated lines of a product are added up. */
    private static SortedMap<Long, Integer> quantitiesByProduct(OrderRequest request) {
        SortedMap<Long, Integer> quantities = new TreeMap<>();
        for (var line : request.getItems()) {
            if (line == null || line.getQuantity() == null || line.getQuantity() < 1) {
                throw new IllegalArgumentException("Quantity must be at least 1");
            }
            quantities.merge(line.getProductId(), line.getQuantity(), Math::addExact);
        }
        return quantities;
    }

    @Override
    public OrderResponse getOrderById(Long id, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Order order = orderRepository.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));
        return mapToResponse(order);
    }

    @Override
    public Page<OrderResponse> getUserOrders(String userEmail, int page, int size) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        Page<Order> orders = orderRepository.findByUserId(user.getId(), Paging.newestFirst(page, size, "createdAt"));
        Map<Long, List<OrderItem>> itemsByOrder = orderItemRepository
                .findByOrderIdIn(orders.map(Order::getId).toList()).stream()
                .collect(Collectors.groupingBy(item -> item.getOrder().getId()));
        return orders.map(order -> OrderMapper.toResponse(order, itemsByOrder.getOrDefault(order.getId(), List.of())));
    }

    @Override
    @Transactional(propagation = Propagation.NEVER)
    @CacheEvict(value = "products", allEntries = true)
    public OrderResponse updateOrderStatus(Long id, String status) {
        OrderResponse response = transactions.execute(tx -> changeStatus(id, status));
        // Only now, with the change committed and no lock held, is the payment provider asked for refunds
        refundProcessor.refundOrder(id);
        return response;
    }

    private OrderResponse changeStatus(Long id, String status) {
        // Locked so a concurrent payment update cannot complete a payment of an order being cancelled
        Order order = orderRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        OrderStatus newStatus;
        try {
            newStatus = OrderStatus.valueOf(status.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid order status: " + status);
        }

        OrderStatus currentStatus = order.getOrderStatus();
        if (!currentStatus.canTransitionTo(newStatus)) {
            throw new IllegalArgumentException(
                    "Invalid status transition from " + currentStatus + " to " + newStatus);
        }

        if (newStatus == OrderStatus.CANCELLED) {
            cancel(order);
        } else {
            if (newStatus == OrderStatus.REFUNDED) {
                settlePayments(order);
            }
            order.setOrderStatus(newStatus);
            orderRepository.save(order);
        }

        return mapToResponse(order);
    }

    @Override
    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public OrderResponse cancelMyOrder(Long id, String userEmail) {
        User user = userRepository.findByEmail(userEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        // Locked so a payment completing at the same moment either wins (order no longer PENDING) or gets a 409
        Order order = orderRepository.findByIdAndUserIdForUpdate(id, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Order not found"));

        if (order.getOrderStatus() != OrderStatus.PENDING) {
            throw new ConflictException("Only unpaid (PENDING) orders can be cancelled");
        }
        cancel(order);
        return mapToResponse(order);
    }

    @Override
    @Transactional
    @CacheEvict(value = "products", allEntries = true)
    public boolean expireUnpaidOrder(Long id, Instant now) {
        // Re-checked under the lock: since it was listed, the order may have been paid, cancelled,
        // or started to wait for an offline payment
        Order order = orderRepository.findByIdForUpdate(id).orElse(null);
        if (order == null || order.getOrderStatus() != OrderStatus.PENDING) {
            return false;
        }
        boolean awaitsOfflinePayment = paymentRepository
                .existsByOrderIdAndPaymentStatusAndPaymentMethodIsOfflineTrue(id, PaymentStatus.PENDING);
        Duration timeToPay = awaitsOfflinePayment ? orderProperties.offlinePendingTtl() : orderProperties.pendingTtl();
        if (!order.getCreatedAt().isBefore(now.minus(timeToPay))) {
            return false;
        }
        cancel(order);
        return true;
    }

    /** Cancels a locked order: returns its stock and settles its payments. */
    private void cancel(Order order) {
        restoreStock(order);
        settlePayments(order);
        order.setOrderStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);
    }

    /** Puts the ordered quantities back; goods of a cancelled order never shipped. */
    private void restoreStock(Order order) {
        List<OrderItem> items = orderItemRepository.findByOrderId(order.getId()).stream()
                .sorted(Comparator.comparing(item -> item.getProduct().getId()))
                .toList();
        for (OrderItem item : items) {
            Product product = productRepository.findByIdForUpdate(item.getProduct().getId())
                    .orElseThrow(() -> new ResourceNotFoundException("Product not found"));
            product.setStockQuantity(product.getStockQuantity() + item.getQuantity());
            productRepository.save(product);
        }
    }

    /**
     * A closed order keeps no open money: pending payments fail, completed ones wait for their refund, which
     * RefundProcessor sends once this is committed.
     */
    private void settlePayments(Order order) {
        List<Payment> changed = new ArrayList<>();
        for (Payment payment : paymentRepository.findByOrderId(order.getId())) {
            PaymentStatus settled = switch (payment.getPaymentStatus()) {
                case PENDING -> PaymentStatus.FAILED;
                case COMPLETED -> PaymentStatus.REFUND_PENDING;
                case FAILED, REFUND_PENDING, REFUNDED -> null;
            };
            if (settled != null) {
                payment.setPaymentStatus(settled);
                changed.add(payment);
            }
        }
        if (!changed.isEmpty()) {
            paymentRepository.saveAll(changed);
        }
    }

    private String generateOrderNumber() {
        return "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    private OrderResponse mapToResponse(Order order) {
        return OrderMapper.toResponse(order, orderItemRepository.findByOrderId(order.getId()));
    }
}
