package com.oms.application.service;

import com.oms.application.port.output.OrderCachePort;
import com.oms.application.port.output.OrderRepositoryPort;
import com.oms.domain.exception.OrderNotFoundException;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderStatus;
import com.oms.domain.model.PagedResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GetOrderServiceTest {

    @Mock
    private OrderRepositoryPort orderRepository;

    @Mock
    private OrderCachePort orderCachePort;

    @InjectMocks
    private GetOrderService getOrderService;

    private UUID orderId;
    private Order dummyOrder;

    @BeforeEach
    void setUp() {
        orderId = UUID.randomUUID();
        dummyOrder = Order.builder()
                .id(orderId)
                .customerName("Alice")
                .status(OrderStatus.PENDING)
                .build();
    }

    @Test
    void shouldReturnFromCacheWhenAvailable() {
        when(orderCachePort.findById(orderId)).thenReturn(Optional.of(dummyOrder));

        Order result = getOrderService.getOrderById(orderId);

        assertEquals(dummyOrder, result);
        verify(orderCachePort, times(1)).findById(orderId);
        verifyNoInteractions(orderRepository);
    }

    @Test
    void shouldReturnFromRepoAndSaveInCacheWhenCacheMiss() {
        when(orderCachePort.findById(orderId)).thenReturn(Optional.empty());
        when(orderRepository.findById(orderId)).thenReturn(Optional.of(dummyOrder));

        Order result = getOrderService.getOrderById(orderId);

        assertEquals(dummyOrder, result);
        verify(orderCachePort, times(1)).findById(orderId);
        verify(orderRepository, times(1)).findById(orderId);
        verify(orderCachePort, times(1)).saveUnlessOlder(dummyOrder);
    }

    @Test
    void shouldThrowExceptionWhenOrderNotFoundInBoth() {
        when(orderCachePort.findById(orderId)).thenReturn(Optional.empty());
        when(orderRepository.findById(orderId)).thenReturn(Optional.empty());

        assertThrows(OrderNotFoundException.class, () -> getOrderService.getOrderById(orderId));
    }

    @Test
    void shouldReturnAllOrdersFromRepo() {
        List<Order> orders = List.of(dummyOrder);
        PagedResult<Order> pagedResult = new PagedResult<>(orders, 0, 20, 1, 1);
        when(orderRepository.findAll(0, 20)).thenReturn(pagedResult);

        PagedResult<Order> result = getOrderService.getAllOrders(0, 20);

        assertEquals(1, result.content().size());
        assertEquals(dummyOrder, result.content().get(0));
        verify(orderRepository, times(1)).findAll(0, 20);
    }

    @Test
    void shouldReturnOrdersByStatusFromRepo() {
        PagedResult<Order> pagedResult = new PagedResult<>(List.of(dummyOrder), 0, 20, 1, 1);
        when(orderRepository.findByStatus(0, 20, OrderStatus.PENDING)).thenReturn(pagedResult);

        PagedResult<Order> result = getOrderService.getOrdersByStatus(0, 20, OrderStatus.PENDING);

        assertEquals(pagedResult, result);
        verify(orderRepository, never()).findAll(anyInt(), anyInt());
    }
}
