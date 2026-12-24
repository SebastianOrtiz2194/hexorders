package com.oms.application.port.output;

import com.oms.domain.model.Order;
import com.oms.domain.model.OrderStatus;
import com.oms.domain.model.PagedResult;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepositoryPort {
    /** Stores a new order. */
    Order save(Order order);

    /** Stores the status of a loaded order, and fails if the order changed after it was loaded. */
    Order updateStatus(Order order);

    Optional<Order> findById(UUID id);
    PagedResult<Order> findAll(int page, int size);
    PagedResult<Order> findByStatus(int page, int size, OrderStatus status);
}
