package com.oms.application.port.input;

import com.oms.domain.model.OrderItem;

import java.util.List;

public record CreateOrderCommand(String customerName, List<OrderItem> items) {
}
