package com.oms.infrastructure.adapter.output.persistence;

import com.oms.domain.model.Order;
import com.oms.domain.model.OrderItem;
import com.oms.domain.model.OrderStatus;
import org.mapstruct.*;

import java.util.List;

@Mapper(componentModel = "spring")
public interface OrderPersistenceMapper {

    default OrderJpaEntity toJpaEntity(Order order) {
        OrderJpaEntity entity = toJpaEntityWithUnlinkedItems(order);
        if (entity != null && entity.getItems() != null) {
            entity.getItems().forEach(item -> item.setOrder(entity));
        }
        return entity;
    }

    OrderJpaEntity toJpaEntityWithUnlinkedItems(Order order);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "order", ignore = true)
    OrderItemJpaEntity toJpaItem(OrderItem item);

    @Mapping(source = "status", target = "status", qualifiedByName = "mapStatus")
    Order toDomainModel(OrderJpaEntity jpaEntity);

    @Mapping(target = "productId", source = "productId")
    OrderItem toDomainItem(OrderItemJpaEntity jpaItem);

    @Named("mapStatus")
    default OrderStatus mapStatus(String status) {
        return status != null ? OrderStatus.valueOf(status) : OrderStatus.PENDING;
    }

    List<Order> toDomainList(List<OrderJpaEntity> jpaEntities);
}
