package com.oms.application.service;

import com.oms.application.port.input.GetOrderUseCase;
import com.oms.application.port.output.OrderCachePort;
import com.oms.application.port.output.OrderRepositoryPort;
import com.oms.domain.exception.OrderNotFoundException;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderStatus;
import com.oms.domain.model.PagedResult;
import lombok.RequiredArgsConstructor;

import java.util.UUID;

@RequiredArgsConstructor
public class GetOrderService implements GetOrderUseCase {

    private final OrderRepositoryPort orderRepository;
    private final OrderCachePort orderCachePort;

    @Override
    public Order getOrderById(UUID id) {
        return orderCachePort.findById(id)
                .orElseGet(() -> {
                    Order orderFromDb = orderRepository.findById(id)
                            .orElseThrow(() -> new OrderNotFoundException("Order with ID " + id + " not found."));
                    
                    orderCachePort.saveUnlessOlder(orderFromDb);
                    return orderFromDb;
                });
    }

    @Override
    public PagedResult<Order> getAllOrders(int page, int size) {
        return orderRepository.findAll(page, size);
    }

    @Override
    public PagedResult<Order> getOrdersByStatus(int page, int size, OrderStatus status) {
        return orderRepository.findByStatus(page, size, status);
    }
}
