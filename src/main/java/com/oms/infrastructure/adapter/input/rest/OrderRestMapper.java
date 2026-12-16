package com.oms.infrastructure.adapter.input.rest;

import com.oms.application.port.input.CreateOrderCommand;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderItem;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface OrderRestMapper {

    CreateOrderCommand toCommand(OrderDTOs.CreateOrderRequest request);

    OrderItem toDomainItem(OrderDTOs.OrderItemRequest request);

    OrderDTOs.OrderResponse toResponseDto(Order order);

    OrderDTOs.OrderItemResponse toResponseItemDto(OrderItem item);
}
