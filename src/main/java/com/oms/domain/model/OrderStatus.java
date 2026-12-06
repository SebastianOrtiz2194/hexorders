package com.oms.domain.model;

import java.util.Set;

public enum OrderStatus {
    DELIVERED(Set.of()),
    CANCELLED(Set.of()),
    SHIPPED(Set.of(DELIVERED, CANCELLED)),
    CONFIRMED(Set.of(SHIPPED, CANCELLED)),
    PENDING(Set.of(CONFIRMED, CANCELLED));

    private final Set<OrderStatus> validTransitions;

    OrderStatus(Set<OrderStatus> validTransitions) {
        this.validTransitions = validTransitions;
    }

    public boolean canTransitionTo(OrderStatus targetStatus) {
        return this.validTransitions.contains(targetStatus);
    }
}
