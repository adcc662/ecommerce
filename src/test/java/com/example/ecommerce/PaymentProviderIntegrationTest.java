package com.example.ecommerce;

import com.example.ecommerce.models.enums.PaymentStatus;
import com.example.ecommerce.payment.PaymentInitiation;
import com.example.ecommerce.payment.PaymentRefund;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Payments with a provider that is slow, fails, or answers after the order has changed. */
class PaymentProviderIntegrationTest extends IntegrationTest {

    private final String transaction = "PAY-" + UUID.randomUUID();
    private Customer admin;
    private Customer customer;
    private long product;
    private long order;

    @BeforeEach
    void setUp() throws Exception {
        admin = registerAdmin();
        customer = register();
        product = product(5);
        order = placeOrder(customer, line(product, 1));
    }

    private ResultActions pay() throws Exception {
        return send(customer, post("/api/orders/{id}/payments", order), "{\"paymentMethodId\":%d}"
                .formatted(scalar("select id from payment_methods where method_name = 'credit_card'")));
    }

    private ResultActions changeOrder(String status) throws Exception {
        return send(admin, patch("/api/orders/{id}/status", order).param("status", status));
    }

    private ResultActions changePayment(String status) throws Exception {
        return send(admin, patch("/api/payments/{id}/status", paymentId()).param("status", status));
    }

    private void providerAnswers(PaymentStatus status) {
        doReturn(new PaymentInitiation(transaction, status)).when(gateway).initiate(any());
    }

    /** The order's newest payment. */
    private long paymentId() {
        return scalar("select max(id) from payments where order_id = ?", order);
    }

    private String paymentStatus() {
        return db.queryForObject("select payment_status from payments where id = ?", String.class, paymentId());
    }

    private String orderStatus() {
        return db.queryForObject("select order_status from orders where id = ?", String.class, order);
    }

    /** Runs a request on another thread while the provider is still working; fails if it has to wait for the payment. */
    private static void meanwhile(Callable<?> request) throws Exception {
        var task = new FutureTask<>(request);
        Thread.startVirtualThread(task);
        task.get(10, TimeUnit.SECONDS);
    }

    // Starting a payment

    @Test
    void thePaymentIsCommittedBeforeTheProviderIsCalled() throws Exception {
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(paymentStatus()).isEqualTo("PENDING");
            return new PaymentInitiation(transaction, PaymentStatus.PENDING);
        }).when(gateway).initiate(any());

        pay().andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(paymentId()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.transactionId").value(transaction))
                .andExpect(jsonPath("$.amount").value(16.82));
    }

    @Test
    void aProviderThatTakesTheMoneyAtOnceMovesTheOrderOn() throws Exception {
        providerAnswers(PaymentStatus.COMPLETED);

        pay().andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(orderStatus()).isEqualTo("PROCESSING");
        verify(gateway, never()).refund(any());
    }

    @Test
    void whenTheProviderFailsTheCustomerCanTryAgain() throws Exception {
        doThrow(new IllegalStateException("provider down")).doCallRealMethod().when(gateway).initiate(any());

        pay().andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.message").value("The payment provider is unavailable. Try again later."));
        assertThat(paymentStatus()).isEqualTo("FAILED");
        assertThat(orderStatus()).isEqualTo("PENDING");

        pay().andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void moneyTakenForAnOrderThatWasCancelledMeanwhileIsReturned() throws Exception {
        doAnswer(call -> {
            meanwhile(() -> send(customer, post("/api/orders/{id}/cancel", order)).andExpect(status().isOk()));
            return new PaymentInitiation(transaction, PaymentStatus.COMPLETED);
        }).when(gateway).initiate(any());

        pay().andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("REFUNDED"));

        verify(gateway).refund(new PaymentRefund(paymentId(), transaction, new BigDecimal("16.82"), "USD"));
        assertThat(orderStatus()).isEqualTo("CANCELLED");
        assertThat(stock(product)).isEqualTo(5);
    }

    @Test
    void aPaymentOfAnOrderThatWasCancelledMeanwhileStaysFailedWhenNoMoneyWasTaken() throws Exception {
        doAnswer(call -> {
            meanwhile(() -> send(customer, post("/api/orders/{id}/cancel", order)).andExpect(status().isOk()));
            return new PaymentInitiation(transaction, PaymentStatus.PENDING);
        }).when(gateway).initiate(any());

        pay().andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.transactionId").value(transaction));

        verify(gateway, never()).refund(any());
        assertThat(orderStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void aPaymentThatAnAdminConfirmedMeanwhileStaysCompleted() throws Exception {
        doAnswer(call -> {
            meanwhile(() -> changePayment("COMPLETED").andExpect(status().isOk()));
            return new PaymentInitiation(transaction, PaymentStatus.PENDING);
        }).when(gateway).initiate(any());

        pay().andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.transactionId").value(transaction));

        assertThat(orderStatus()).isEqualTo("PROCESSING");
        verify(gateway, never()).refund(any());
    }

    // Refunds

    @Test
    void cancellingAPaidOrderIsCommittedBeforeTheProviderIsAskedForTheRefund() throws Exception {
        providerAnswers(PaymentStatus.COMPLETED);
        pay().andExpect(status().isCreated());
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(orderStatus()).isEqualTo("CANCELLED");
            assertThat(paymentStatus()).isEqualTo("REFUND_PENDING");
            return null;
        }).when(gateway).refund(any());

        changeOrder("CANCELLED").andExpect(status().isOk()).andExpect(jsonPath("$.orderStatus").value("CANCELLED"));

        verify(gateway).refund(new PaymentRefund(paymentId(), transaction, new BigDecimal("16.82"), "USD"));
        assertThat(paymentStatus()).isEqualTo("REFUNDED");
        assertThat(stock(product)).isEqualTo(5);
    }

    @Test
    void aRefundThatFailedIsShownToAdminsAndCanBeRepeated() throws Exception {
        providerAnswers(PaymentStatus.COMPLETED);
        pay().andExpect(status().isCreated());
        doThrow(new IllegalStateException("provider down")).doCallRealMethod().when(gateway).refund(any());

        changeOrder("CANCELLED").andExpect(status().isOk());

        assertThat(orderStatus()).isEqualTo("CANCELLED");
        send(admin, get("/api/admin/payments").param("status", "REFUND_PENDING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(paymentId()));

        changePayment("REFUNDED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        changePayment("REFUNDED").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid payment status transition from REFUNDED to REFUNDED"));
        assertThat(orderStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void refundingADeliveredOrderAlsoWaitsForTheProvider() throws Exception {
        providerAnswers(PaymentStatus.COMPLETED);
        pay().andExpect(status().isCreated());
        changeOrder("SHIPPED").andExpect(status().isOk());
        changeOrder("DELIVERED").andExpect(status().isOk());
        doThrow(new IllegalStateException("provider down")).doCallRealMethod().when(gateway).refund(any());

        changePayment("REFUNDED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUND_PENDING"));
        assertThat(orderStatus()).isEqualTo("REFUNDED");

        changePayment("REFUNDED").andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(orderStatus()).isEqualTo("REFUNDED");
    }

    @Test
    void refundingAnOrderRefundsItsPayment() throws Exception {
        providerAnswers(PaymentStatus.COMPLETED);
        pay().andExpect(status().isCreated());
        changeOrder("SHIPPED").andExpect(status().isOk());
        changeOrder("DELIVERED").andExpect(status().isOk());

        changeOrder("REFUNDED").andExpect(status().isOk());

        verify(gateway).refund(new PaymentRefund(paymentId(), transaction, new BigDecimal("16.82"), "USD"));
        assertThat(paymentStatus()).isEqualTo("REFUNDED");
    }

    @Test
    void waitingForARefundCannotBeSetByHand() throws Exception {
        providerAnswers(PaymentStatus.COMPLETED);
        pay().andExpect(status().isCreated());

        changePayment("REFUND_PENDING").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message")
                        .value("Invalid payment status transition from COMPLETED to REFUND_PENDING"));

        assertThat(paymentStatus()).isEqualTo("COMPLETED");
        assertThatThrownBy(() -> db.update("update payments set payment_status = 'NOPE' where id = ?", paymentId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
