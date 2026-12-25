package com.oms.application.port.output;

import com.oms.domain.exception.StaleOrderException;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderStatus;
import com.oms.domain.model.PagedResult;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepositoryPort {
    Order add(Order order);
    Order updateStatus(Order order) throws StaleOrderException;
    Optional<Order> findById(UUID id);
    PagedResult<Order> findAll(int page, int size);
    PagedResult<Order> findByStatus(int page, int size, OrderStatus status);
}
