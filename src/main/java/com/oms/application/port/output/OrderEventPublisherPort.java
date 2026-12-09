package com.oms.application.port.output;

import com.oms.domain.event.OrderCreatedEvent;

public interface OrderEventPublisherPort {
    void publish(OrderCreatedEvent event);
}
