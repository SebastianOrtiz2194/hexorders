package com.oms.application.port.input;

import com.oms.domain.model.Order;

public interface CreateOrderUseCase {
    Order createOrder(Order orderCommand);
}
