package com.oms.infrastructure.adapter.input.kafka;

import com.oms.application.port.output.OrderCachePort;
import com.oms.domain.event.OrderCreatedEvent;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("OrderEventConsumer — Kafka Resilience Tests")
class OrderEventConsumerTest {

    @Mock
    private OrderCachePort cachePort;

    @InjectMocks
    private OrderEventConsumer consumer;

    private static final String TOPIC = "order-events";
    private static final int PARTITION = 0;
    private static final long OFFSET = 42L;

    private OrderCreatedEvent validEvent() {
        return new OrderCreatedEvent(
                UUID.fromString("11111111-1111-1111-1111-111111111111"),
                "Alice Johnson",
                new BigDecimal("300.00"),
                "PENDING",
                java.time.LocalDateTime.now(),
                java.time.LocalDateTime.now(),
                3L,
                java.util.Collections.emptyList()
        );
    }

    @Nested
    @DisplayName("Happy Path")
    class HappyPath {

        @Test
        @DisplayName("Should process valid event and save to cache")
        void shouldProcessValidEventAndSaveToCache() {
            OrderCreatedEvent event = validEvent();

            consumer.consumeOrderCreated(event);

            ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
            verify(cachePort, times(1)).saveUnlessOlder(orderCaptor.capture());

            Order cached = orderCaptor.getValue();
            assertThat(cached.getId()).isEqualTo(event.orderId());
            assertThat(cached.getCustomerName()).isEqualTo(event.customerName());
            assertThat(cached.getStatus()).isEqualTo(OrderStatus.PENDING);
            assertThat(cached.getTotalAmount()).isEqualByComparingTo(new BigDecimal("300.00"));
            assertThat(cached.getVersion()).isEqualTo(3L);
        }

        @Test
        @DisplayName("Should process event with CONFIRMED status correctly")
        void shouldProcessEventWithConfirmedStatus() {
            OrderCreatedEvent event = new OrderCreatedEvent(
                    UUID.randomUUID(), 
                    "Bob Smith", 
                    new BigDecimal("150.00"), 
                    "CONFIRMED",
                    java.time.LocalDateTime.now(),
                    java.time.LocalDateTime.now(),
                    3L,
                    java.util.Collections.emptyList()
            );

            consumer.consumeOrderCreated(event);

            ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
            verify(cachePort).saveUnlessOlder(captor.capture());
            assertThat(captor.getValue().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        }
    }

    @Nested
    @DisplayName("Null & Invalid Payload Handling (Non-Retryable)")
    class NullPayloadHandling {

        @Test
        @DisplayName("Should skip processing when event payload is null")
        void shouldSkipWhenEventIsNull() {
            consumer.consumeOrderCreated(null);

            verify(cachePort, never()).saveUnlessOlder(any());
        }

        @Test
        @DisplayName("Should skip processing when orderId is null")
        void shouldSkipWhenOrderIdIsNull() {
            OrderCreatedEvent event = new OrderCreatedEvent(
                    null, 
                    "Alice", 
                    new BigDecimal("100.00"), 
                    "PENDING",
                    java.time.LocalDateTime.now(),
                    java.time.LocalDateTime.now(),
                    3L,
                    java.util.Collections.emptyList()
            );

            consumer.consumeOrderCreated(event);

            verify(cachePort, never()).saveUnlessOlder(any());
        }

        @Test
        @DisplayName("Should skip processing when customerName is null")
        void shouldSkipWhenCustomerNameIsNull() {
            OrderCreatedEvent event = new OrderCreatedEvent(
                    UUID.randomUUID(), 
                    null, 
                    new BigDecimal("100.00"), 
                    "PENDING",
                    java.time.LocalDateTime.now(),
                    java.time.LocalDateTime.now(),
                    3L,
                    java.util.Collections.emptyList()
            );

            consumer.consumeOrderCreated(event);

            verify(cachePort, never()).saveUnlessOlder(any());
        }

        @Test
        @DisplayName("Should skip processing when status is null")
        void shouldSkipWhenStatusIsNull() {
            OrderCreatedEvent event = new OrderCreatedEvent(
                    UUID.randomUUID(), 
                    "Alice", 
                    new BigDecimal("100.00"), 
                    null,
                    java.time.LocalDateTime.now(),
                    java.time.LocalDateTime.now(),
                    3L,
                    java.util.Collections.emptyList()
            );

            consumer.consumeOrderCreated(event);

            verify(cachePort, never()).saveUnlessOlder(any());
        }

        @Test
        @DisplayName("Should not throw on invalid status — non-retryable error is caught internally")
        void shouldNotThrowOnInvalidStatus() {
            OrderCreatedEvent event = new OrderCreatedEvent(
                    UUID.randomUUID(), 
                    "Alice", 
                    new BigDecimal("100.00"), 
                    "INVALID_STATUS",
                    java.time.LocalDateTime.now(),
                    java.time.LocalDateTime.now(),
                    3L,
                    java.util.Collections.emptyList()
            );

            consumer.consumeOrderCreated(event);

            verify(cachePort, never()).saveUnlessOlder(any());
        }
    }

    @Nested
    @DisplayName("Retryable Errors (Re-thrown for retry + DLQ)")
    class RetryableErrors {

        @Test
        @DisplayName("Should re-throw RuntimeException from cache for DefaultErrorHandler to retry")
        void shouldRethrowRuntimeExceptionFromCache() {
            OrderCreatedEvent event = validEvent();
            doThrow(new RuntimeException("Redis connection timeout"))
                    .when(cachePort).saveUnlessOlder(any(Order.class));

            assertThatThrownBy(() ->
                    consumer.consumeOrderCreated(event))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessageContaining("Redis connection timeout");
        }

        @Test
        @DisplayName("Should re-throw any unexpected exception from cache save")
        void shouldRethrowUnexpectedExceptionFromCacheSave() {
            OrderCreatedEvent event = validEvent();
            doThrow(new RuntimeException("Serialization failure"))
                    .when(cachePort).saveUnlessOlder(any(Order.class));

            assertThatThrownBy(() ->
                    consumer.consumeOrderCreated(event))
                    .isInstanceOf(RuntimeException.class)
                    .hasMessageContaining("Serialization failure");

            verify(cachePort, times(1)).saveUnlessOlder(any());
        }
    }
}
