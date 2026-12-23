package com.example.ecommerce.service;

import com.example.ecommerce.config.OrderProperties;
import com.example.ecommerce.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UnpaidOrderExpiryJobTest {

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final OrderService orderService = mock(OrderService.class);
    private final UnpaidOrderExpiryJob job = new UnpaidOrderExpiryJob(
            orderRepository, orderService, new OrderProperties(Duration.ofMinutes(30), Duration.ofDays(7), 3, 100));

    private static List<Long> ids(long fromInclusive, long toInclusive) {
        return LongStream.rangeClosed(fromInclusive, toInclusive).boxed().toList();
    }

    @Test
    void expiresEveryPendingOrderOlderThanTheTtlPageByPage() {
        when(orderRepository.findExpiredPendingIds(any(), any(), eq(0L), any(Pageable.class))).thenReturn(ids(1, 100));
        when(orderRepository.findExpiredPendingIds(any(), any(), eq(100L), any(Pageable.class))).thenReturn(ids(101, 102));

        Instant before = Instant.now();
        int expired = job.expireUnpaidOrders();
        Instant after = Instant.now();

        assertThat(expired).isZero(); // the mocked service reports nothing actually cancelled
        for (long id = 1; id <= 102; id++) {
            verify(orderService).expireUnpaidOrder(eq(id), any());
        }
        var cutoff = org.mockito.ArgumentCaptor.forClass(Instant.class);
        var offlineCutoff = org.mockito.ArgumentCaptor.forClass(Instant.class);
        verify(orderRepository).findExpiredPendingIds(
                cutoff.capture(), offlineCutoff.capture(), eq(0L), any(Pageable.class));
        assertThat(cutoff.getValue().plus(Duration.ofMinutes(30))).isBetween(before, after);
        assertThat(offlineCutoff.getValue().plus(Duration.ofDays(7))).isBetween(before, after);
    }

    @Test
    void oneFailingOrderDoesNotStopTheOthers() {
        when(orderRepository.findExpiredPendingIds(any(), any(), eq(0L), any(Pageable.class))).thenReturn(List.of(1L, 2L));
        doThrow(new RuntimeException("boom")).when(orderService).expireUnpaidOrder(eq(1L), any());
        when(orderService.expireUnpaidOrder(eq(2L), any())).thenReturn(true);

        assertThat(job.expireUnpaidOrders()).isEqualTo(1);
        verify(orderService).expireUnpaidOrder(eq(2L), any());
    }
}
