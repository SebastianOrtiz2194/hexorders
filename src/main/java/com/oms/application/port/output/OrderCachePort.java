package com.oms.application.port.output;

import com.oms.domain.model.Order;
import java.util.Optional;
import java.util.UUID;

public interface OrderCachePort {
    /** Stores the order, unless the cache already holds a newer version of it. */
    void save(Order order);
    Optional<Order> findById(UUID id);
}
