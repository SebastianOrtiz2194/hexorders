package com.oms.application.service;

import com.oms.application.port.input.CreateOrderCommand;
import com.oms.application.port.output.OrderEventPublisherPort;
import com.oms.application.port.output.OrderRepositoryPort;
import com.oms.domain.event.OrderCreatedEvent;
import com.oms.domain.exception.InvalidOrderException;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderItem;
import com.oms.domain.model.OrderStatus;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

// Unit tests for CreateOrderService.
@ExtendWith(MockitoExtension.class)
class CreateOrderServiceTest {

    @Mock
    private OrderRepositoryPort orderRepository;

    @Mock
    private OrderEventPublisherPort eventPublisher;

    @InjectMocks
    private CreateOrderService createOrderService;

    private CreateOrderCommand command;

    @BeforeEach
    void setUp() {
        OrderItem item = OrderItem.builder().productId("1").productName("Keyboard").quantity(1).unitPrice(BigDecimal.TEN).build();
        command = new CreateOrderCommand("Bob", List.of(item));
    }

    /**
     * Verifies the successful creation flow: validation, persistence, and event
     * publication.
     */
    @Test
    void createOrderSuccessFlow() {
        // Arrange: Simulate persistence behavior where save() returns the provided
        // object.
        when(orderRepository.save(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        // Act
        Order result = createOrderService.createOrder(command);

        // Assert: Domain initialization (id assignment and initial PENDING status).
        assertNotNull(result.getId());
        assertEquals(OrderStatus.PENDING, result.getStatus());

        // Assert: Interaction with the persistence adapter.
        verify(orderRepository, times(1)).save(any(Order.class));

        // Assert: Interaction with the event publisher.
        verify(eventPublisher, times(1)).publish(any(OrderCreatedEvent.class));
    }

    @Test
    @DisplayName("createOrder() rejects a command with a blank customer name and no items")
    void shouldRejectInvalidCommand() {
        CreateOrderCommand invalid = new CreateOrderCommand(" ", List.of());

        assertThrows(InvalidOrderException.class, () -> createOrderService.createOrder(invalid));

        verify(orderRepository, never()).save(any());
    }
}
