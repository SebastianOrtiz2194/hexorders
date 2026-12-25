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

    @Test
    void createOrderSuccessFlow() {
        when(orderRepository.add(any(Order.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Order result = createOrderService.createOrder(command);

        assertNotNull(result.getId());
        assertEquals(OrderStatus.PENDING, result.getStatus());

        verify(orderRepository, times(1)).add(any(Order.class));

        verify(eventPublisher, times(1)).publish(any(OrderCreatedEvent.class));
    }

    @Test
    @DisplayName("createOrder() rejects a command with a blank customer name and no items")
    void shouldRejectInvalidCommand() {
        CreateOrderCommand invalid = new CreateOrderCommand(" ", List.of());

        assertThrows(InvalidOrderException.class, () -> createOrderService.createOrder(invalid));

        verify(orderRepository, never()).add(any());
    }
}
