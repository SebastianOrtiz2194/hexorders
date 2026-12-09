package com.oms.application.port.output;

import com.oms.domain.model.Order;
import java.util.Optional;
import java.util.UUID;

public interface OrderCachePort {
    void save(Order order);
    Optional<Order> findById(UUID id);
    void evict(UUID id);
    boolean existsById(UUID id);
}
