package com.oms.application.port.input;

import com.oms.domain.model.OrderStatus;
import java.util.UUID;
import com.oms.domain.model.Order;

public interface UpdateOrderStatusUseCase {
    Order updateStatus(UUID id, OrderStatus newStatus);
}
