package com.oms.application.service;

import com.oms.application.port.output.OrderCachePort;
import com.oms.application.port.output.OrderRepositoryPort;
import com.oms.domain.exception.InvalidOrderException;
import com.oms.domain.exception.OrderNotFoundException;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UpdateOrderStatusServiceTest {

    @Mock
    private OrderRepositoryPort orderRepository;

    @Mock
    private OrderCachePort orderCachePort;

    @InjectMocks
    private UpdateOrderStatusService updateOrderStatusService;

    private UUID orderId;
    private Order pendingOrder;

    @BeforeEach
    void setUp() {
        orderId = UUID.randomUUID();
        pendingOrder = Order.builder()
                .id(orderId)
                .customerName("Alice")
                .status(OrderStatus.PENDING)
                .build();
    }

    @Test
    @DisplayName("updateStatus() successfully transitions state, saves to repository, and caches the new order")
    void shouldUpdateStatusAndCacheTheNewOrder() {
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(pendingOrder));
        when(orderRepository.updateStatus(any(Order.class))).thenAnswer(i -> i.getArgument(0));

        Order result = updateOrderStatusService.updateStatus(orderId, OrderStatus.CONFIRMED);

        assertEquals(OrderStatus.CONFIRMED, result.getStatus());
        verify(orderRepository, times(1)).findById(orderId);
        verify(orderRepository, times(1)).updateStatus(any(Order.class));
        verify(orderCachePort, times(1)).saveUnlessOlder(result);
    }

    @Test
    @DisplayName("updateStatus() throws OrderNotFoundException when order does not exist in repository")
    void shouldThrowExceptionWhenOrderNotFound() {
        when(orderRepository.findById(orderId)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, 
                () -> updateOrderStatusService.updateStatus(orderId, OrderStatus.CONFIRMED));

        verify(orderRepository, times(1)).findById(orderId);
        verify(orderRepository, never()).updateStatus(any());
        verify(orderCachePort, never()).saveUnlessOlder(any());
    }

    @Test
    @DisplayName("updateStatus() throws InvalidOrderException on invalid transition without saving or caching")
    void shouldThrowExceptionOnInvalidTransition() {
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(pendingOrder));

        assertThrows(InvalidOrderException.class, 
                () -> updateOrderStatusService.updateStatus(orderId, OrderStatus.DELIVERED));

        verify(orderRepository, times(1)).findById(orderId);
        verify(orderRepository, never()).updateStatus(any());
        verify(orderCachePort, never()).saveUnlessOlder(any());
    }

    @Test
    @DisplayName("updateStatus() never reads the cache: the cached copy can be older than the stored order")
    void shouldNotReadTheOrderFromTheCache() {
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(pendingOrder));
        when(orderRepository.updateStatus(any(Order.class))).thenAnswer(i -> i.getArgument(0));

        updateOrderStatusService.updateStatus(orderId, OrderStatus.CONFIRMED);

        verify(orderCachePort, never()).findById(any());
    }
}
