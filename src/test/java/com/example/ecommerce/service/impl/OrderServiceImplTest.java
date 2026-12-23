package com.example.ecommerce.service.impl;

import com.example.ecommerce.config.PricingProperties;
import com.example.ecommerce.exception.ResourceNotFoundException;
import com.example.ecommerce.models.dto.request.OrderItemRequest;
import com.example.ecommerce.models.dto.request.OrderRequest;
import com.example.ecommerce.models.entity.Address;
import com.example.ecommerce.models.entity.Order;
import com.example.ecommerce.models.entity.Product;
import com.example.ecommerce.models.entity.User;
import com.example.ecommerce.models.enums.OrderStatus;
import com.example.ecommerce.repository.AddressRepository;
import com.example.ecommerce.repository.OrderItemRepository;
import com.example.ecommerce.repository.OrderRepository;
import com.example.ecommerce.repository.ProductRepository;
import com.example.ecommerce.repository.ShoppingCartRepository;
import com.example.ecommerce.repository.UserRepository;
import com.example.ecommerce.service.RefundProcessor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private AddressRepository addressRepository;

    @Mock
    private OrderItemRepository orderItemRepository;

    @Mock
    private ShoppingCartRepository shoppingCartRepository;

    @Spy
    private PricingProperties pricing = new PricingProperties(BigDecimal.ZERO, BigDecimal.ZERO);
    @org.mockito.Spy
    private com.example.ecommerce.config.OrderProperties orderProperties =
            new com.example.ecommerce.config.OrderProperties(java.time.Duration.ofMinutes(30), java.time.Duration.ofDays(7), 3, 100);
    @Mock
    private RefundProcessor refundProcessor;
    @Spy
    private TransactionOperations transactions = TransactionOperations.withoutTransaction();

    @InjectMocks
    private OrderServiceImpl orderService;

    @Test
    void getOrderByIdScopesLookupToAuthenticatedUser() {
        User user = User.builder().id(10L).email("user@example.com").emailVerifiedAt(Instant.EPOCH).build();
        Order order = Order.builder()
                .id(99L)
                .orderNumber("ORD-123")
                .orderStatus(OrderStatus.PENDING)
                .subtotal(BigDecimal.TEN)
                .taxAmount(BigDecimal.ZERO)
                .shippingCost(BigDecimal.ZERO)
                .totalAmount(BigDecimal.TEN)
                .build();

        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(orderRepository.findByIdAndUserId(99L, 10L)).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderId(99L)).thenReturn(List.of());

        orderService.getOrderById(99L, "user@example.com");

        verify(orderRepository).findByIdAndUserId(99L, 10L);
    }

    @Test
    void createOrderRejectsAddressThatDoesNotBelongToUser() {
        User user = User.builder().id(10L).email("user@example.com").emailVerifiedAt(Instant.EPOCH).build();
        OrderRequest request = OrderRequest.builder()
                .shippingAddressId(1L)
                .billingAddressId(2L)
                .items(List.of(OrderItemRequest.builder().productId(3L).quantity(1).build()))
                .build();

        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(addressRepository.findByIdAndUserId(1L, 10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.createOrder(request, "user@example.com", null))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessage("Shipping address not found");

        verify(productRepository, never()).findByIdForUpdate(any());
    }

    @Test
    void createOrderDecrementsProductStockInsideCheckout() {
        User user = User.builder().id(10L).email("user@example.com").emailVerifiedAt(Instant.EPOCH).build();
        Address address = Address.builder().id(1L).user(user).build();
        Product product = Product.builder()
                .id(3L)
                .name("Laptop")
                .price(BigDecimal.TEN)
                .stockQuantity(5)
                .isActive(true)
                .build();
        OrderRequest request = OrderRequest.builder()
                .shippingAddressId(1L)
                .billingAddressId(1L)
                .items(List.of(OrderItemRequest.builder().productId(3L).quantity(2).build()))
                .build();

        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(addressRepository.findByIdAndUserId(1L, 10L)).thenReturn(Optional.of(address));
        when(productRepository.findByIdForUpdate(3L)).thenReturn(Optional.of(product));
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orderItemRepository.findByOrderId(any())).thenReturn(List.of());

        orderService.createOrder(request, "user@example.com", null);

        assertThat(product.getStockQuantity()).isEqualTo(3);
        verify(productRepository).save(product);
    }

    @Test
    void createOrderRejectsNullQuantityBeforeStockLookup() {
        assertCreateOrderRejectsInvalidQuantity(null);
    }

    @Test
    void createOrderRejectsZeroQuantityBeforeStockLookup() {
        assertCreateOrderRejectsInvalidQuantity(0);
    }

    @Test
    void createOrderRejectsNegativeQuantityBeforeStockLookup() {
        assertCreateOrderRejectsInvalidQuantity(-1);
    }

    @Test
    void updateOrderStatusAllowsValidTransition() {
        Order order = Order.builder()
                .id(99L)
                .orderNumber("ORD-123")
                .orderStatus(OrderStatus.PENDING)
                .subtotal(BigDecimal.TEN)
                .taxAmount(BigDecimal.ZERO)
                .shippingCost(BigDecimal.ZERO)
                .totalAmount(BigDecimal.TEN)
                .build();

        when(orderRepository.findByIdForUpdate(99L)).thenReturn(Optional.of(order));
        when(orderItemRepository.findByOrderId(99L)).thenReturn(List.of());

        orderService.updateOrderStatus(99L, "processing");

        assertThat(order.getOrderStatus()).isEqualTo(OrderStatus.PROCESSING);
        verify(orderRepository).save(order);
    }

    @Test
    void updateOrderStatusRejectsInvalidTransition() {
        Order order = Order.builder()
                .id(99L)
                .orderStatus(OrderStatus.DELIVERED)
                .build();

        when(orderRepository.findByIdForUpdate(99L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateOrderStatus(99L, "PENDING"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid status transition from DELIVERED to PENDING");

        verify(orderRepository, never()).save(any(Order.class));
    }

    @Test
    void updateOrderStatusRejectsUnknownStatusWithCleanMessage() {
        Order order = Order.builder()
                .id(99L)
                .orderStatus(OrderStatus.PENDING)
                .build();

        when(orderRepository.findByIdForUpdate(99L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> orderService.updateOrderStatus(99L, "NOT_A_STATUS"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid order status: NOT_A_STATUS");

        verify(orderRepository, never()).save(any(Order.class));
    }

    private void assertCreateOrderRejectsInvalidQuantity(Integer quantity) {
        User user = User.builder().id(10L).email("user@example.com").emailVerifiedAt(Instant.EPOCH).build();
        Address address = Address.builder().id(1L).user(user).build();
        OrderRequest request = OrderRequest.builder()
                .shippingAddressId(1L)
                .billingAddressId(1L)
                .items(List.of(OrderItemRequest.builder().productId(3L).quantity(quantity).build()))
                .build();

        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(addressRepository.findByIdAndUserId(1L, 10L)).thenReturn(Optional.of(address));

        assertThatThrownBy(() -> orderService.createOrder(request, "user@example.com", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Quantity must be at least 1");

        verify(orderRepository, never()).save(any(Order.class));
        verify(productRepository, never()).findByIdForUpdate(any());
    }
}
