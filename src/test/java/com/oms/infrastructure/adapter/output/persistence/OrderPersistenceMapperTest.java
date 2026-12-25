package com.oms.infrastructure.adapter.output.persistence;

import com.oms.domain.model.Order;
import com.oms.domain.model.OrderItem;
import com.oms.domain.model.OrderStatus;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class OrderPersistenceMapperTest {

    private final OrderPersistenceMapper mapper = Mappers.getMapper(OrderPersistenceMapper.class);

    @Test
    void shouldMapDomainToJpaEntity() {
        UUID id = UUID.randomUUID();
        OrderItem item = OrderItem.builder().productId("p1").quantity(1).unitPrice(BigDecimal.TEN).build();
        Order order = Order.builder()
                .id(id)
                .customerName("Alice")
                .status(OrderStatus.PENDING)
                .totalAmount(BigDecimal.TEN)
                .version(3L)
                .items(List.of(item))
                .build();

        OrderJpaEntity entity = mapper.toJpaEntity(order);

        assertEquals(id, entity.getId());
        assertEquals("Alice", entity.getCustomerName());
        assertEquals("PENDING", entity.getStatus());
        assertEquals(3L, entity.getVersion());
        assertEquals(1, entity.getItems().size());
        assertEquals(entity, entity.getItems().get(0).getOrder());
    }

    @Test
    void shouldLeaveVersionNullForNewOrder() {
        OrderItem item = OrderItem.builder()
                .productId("p1")
                .productName("Prod 1")
                .quantity(1)
                .unitPrice(BigDecimal.TEN)
                .build();
        Order order = Order.create("Alice", List.of(item));

        OrderJpaEntity entity = mapper.toJpaEntity(order);

        assertNull(entity.getVersion(), "Spring Data only recognizes a new order by its null version");
    }

    @Test
    void shouldMapJpaEntityToDomain() {
        UUID id = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();
        OrderItemJpaEntity itemEntity = OrderItemJpaEntity.builder()
                .productId("p2")
                .productName("Prod 2")
                .quantity(3)
                .unitPrice(new BigDecimal("5.00"))
                .build();
        
        OrderJpaEntity entity = OrderJpaEntity.builder()
                .id(id)
                .customerName("Bob")
                .status("CONFIRMED")
                .totalAmount(new BigDecimal("15.00"))
                .createdAt(now)
                .version(5L)
                .items(List.of(itemEntity))
                .build();

        Order domain = mapper.toDomainModel(entity);

        assertEquals(id, domain.getId());
        assertEquals("Bob", domain.getCustomerName());
        assertEquals(OrderStatus.CONFIRMED, domain.getStatus());
        assertEquals(new BigDecimal("15.00"), domain.getTotalAmount());
        assertEquals(now, domain.getCreatedAt());
        assertEquals(5L, domain.getVersion());
        assertEquals(1, domain.getItems().size());
        assertEquals("p2", domain.getItems().get(0).getProductId());
    }

    @Test
    void shouldHandleNullItems() {
        Order order = Order.builder()
                .customerName("No Items")
                .items(null)
                .build();

        OrderJpaEntity entity = mapper.toJpaEntity(order);

        assertNotNull(entity);
        assertNull(entity.getItems());
    }

    @Test
    void shouldMapListToDomain() {
        OrderJpaEntity entity = OrderJpaEntity.builder()
                .customerName("List Test")
                .status("PENDING")
                .totalAmount(BigDecimal.ZERO)
                .items(Collections.emptyList())
                .build();

        List<Order> domains = mapper.toDomainList(List.of(entity));

        assertEquals(1, domains.size());
        assertEquals("List Test", domains.get(0).getCustomerName());
    }
}
