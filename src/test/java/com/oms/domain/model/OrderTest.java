package com.oms.domain.model;

import com.oms.domain.exception.InvalidOrderException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OrderTest {

    @Test
    void shouldHandleStatusTransitionsCorrectly() {
        Order order = Order.create("Jane", List.of(OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(1)
                .unitPrice(BigDecimal.TEN)
                .build()));

        assertEquals(OrderStatus.PENDING, order.getStatus());

        order.updateStatus(OrderStatus.CONFIRMED);
        assertEquals(OrderStatus.CONFIRMED, order.getStatus());
        assertNotNull(order.getUpdatedAt());

        assertThrows(InvalidOrderException.class, () -> order.updateStatus(OrderStatus.PENDING));

        order.updateStatus(OrderStatus.SHIPPED);
        assertEquals(OrderStatus.SHIPPED, order.getStatus());

        order.updateStatus(OrderStatus.DELIVERED);
        assertEquals(OrderStatus.DELIVERED, order.getStatus());

        assertThrows(InvalidOrderException.class, () -> order.updateStatus(OrderStatus.CANCELLED));
    }

    private Order createOrderWith(OrderItem item) {
        return Order.create("Valid Customer", List.of(item));
    }

    @Test
    void shouldRejectItemWithNullQuantity() {
        OrderItem item = OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(null)
                .unitPrice(BigDecimal.TEN)
                .build();

        Exception ex = assertThrows(InvalidOrderException.class,
                () -> createOrderWith(item));
        assertEquals("Quantity must be strictly positive", ex.getMessage());
    }

    @Test
    void shouldRejectItemWithZeroOrNegativeQuantity() {
        assertThrows(InvalidOrderException.class, () -> createOrderWith(
                OrderItem.builder().productId("sku-1").productName("Keyboard").quantity(0).unitPrice(BigDecimal.TEN).build()));
        assertThrows(InvalidOrderException.class, () -> createOrderWith(
                OrderItem.builder().productId("sku-1").productName("Keyboard").quantity(-3).unitPrice(BigDecimal.TEN).build()));
    }

    @Test
    void shouldRejectItemWithNullUnitPrice() {
        OrderItem item = OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(2)
                .unitPrice(null)
                .build();

        Exception ex = assertThrows(InvalidOrderException.class,
                () -> createOrderWith(item));
        assertEquals("Unit price must be strictly positive", ex.getMessage());
    }

    @Test
    void shouldRejectItemWithZeroOrNegativeUnitPrice() {
        assertThrows(InvalidOrderException.class, () -> createOrderWith(
                OrderItem.builder().productId("sku-1").productName("Keyboard").quantity(2).unitPrice(BigDecimal.ZERO).build()));
        assertThrows(InvalidOrderException.class, () -> createOrderWith(
                OrderItem.builder().productId("sku-1").productName("Keyboard").quantity(2).unitPrice(new BigDecimal("-5.00")).build()));
    }

    @Test
    void shouldRejectItemWithBlankProductId() {
        OrderItem item = OrderItem.builder()
                .productId("   ")
                .productName("Keyboard")
                .quantity(1)
                .unitPrice(BigDecimal.TEN)
                .build();

        Exception ex = assertThrows(InvalidOrderException.class,
                () -> createOrderWith(item));
        assertEquals("Product ID cannot be blank", ex.getMessage());
    }

    @Test
    void shouldRejectItemWithBlankProductName() {
        OrderItem item = OrderItem.builder()
                .productId("sku-1")
                .productName(" ")
                .quantity(1)
                .unitPrice(BigDecimal.TEN)
                .build();

        Exception ex = assertThrows(InvalidOrderException.class,
                () -> createOrderWith(item));
        assertEquals("Product name cannot be blank", ex.getMessage());
    }

    @Test
    void shouldRejectUnitPriceWithFractionsOfACent() {
        OrderItem item = OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(3)
                .unitPrice(new BigDecimal("0.335"))
                .build();

        Exception ex = assertThrows(InvalidOrderException.class,
                () -> createOrderWith(item));
        assertEquals("Unit price cannot have more than 2 decimals", ex.getMessage());
    }

    @Test
    void shouldAcceptUnitPriceWithTrailingZeros() {
        OrderItem item = OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(2)
                .unitPrice(new BigDecimal("0.500"))
                .build();

        assertEquals(0, BigDecimal.ONE.compareTo(createOrderWith(item).getTotalAmount()));
    }

    @Test
    void shouldFailLoudlyWhenComputingSubtotalOnUnvalidatedItem() {
        assertThrows(IllegalStateException.class,
                () -> OrderItem.builder().build().calculateSubtotal());
    }

    @Test
    void shouldSuccessfullyCreateValidOrderUsingFactoryMethod() {
        OrderItem item = OrderItem.builder()
                .productId("sku-123")
                .productName("Mechanical Keyboard")
                .quantity(2)
                .unitPrice(new BigDecimal("50.00"))
                .build();

        Order order = Order.create("John Doe", List.of(item));

        assertNotNull(order.getId());
        assertEquals("John Doe", order.getCustomerName());
        assertEquals(OrderStatus.PENDING, order.getStatus());
        assertEquals(new BigDecimal("100.00"), order.getTotalAmount());
        assertNotNull(order.getCreatedAt());
        assertNotNull(order.getUpdatedAt());
        assertEquals(1, order.getItems().size());
        assertEquals("sku-123", order.getItems().get(0).getProductId());
    }

    @Test
    void shouldThrowExceptionWhenCreatingOrderWithEmptyCustomerName() {
        OrderItem item = OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(1)
                .unitPrice(BigDecimal.TEN)
                .build();

        assertThrows(InvalidOrderException.class, () -> Order.create("", List.of(item)));
        assertThrows(InvalidOrderException.class, () -> Order.create("   ", List.of(item)));
        assertThrows(InvalidOrderException.class, () -> Order.create(null, List.of(item)));
    }

    @Test
    void shouldThrowExceptionWhenCreatingOrderWithNullOrEmptyItems() {
        Exception ex = assertThrows(InvalidOrderException.class, () -> Order.create("Alice", Collections.emptyList()));
        assertEquals("Order must have at least one item", ex.getMessage());
        assertThrows(InvalidOrderException.class, () -> Order.create("Alice", null));
    }

    @Test
    void shouldThrowExceptionWhenCreatingOrderWithInvalidItem() {
        OrderItem invalidItem = OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(-1)
                .unitPrice(BigDecimal.TEN)
                .build();

        assertThrows(InvalidOrderException.class, () -> Order.create("Alice", List.of(invalidItem)));
    }

    @Test
    void shouldMakeDefensiveCopyOfItemsOnCreation() {
        OrderItem item = OrderItem.builder()
                .productId("sku-1")
                .productName("Keyboard")
                .quantity(1)
                .unitPrice(BigDecimal.TEN)
                .build();

        List<OrderItem> mutableList = new ArrayList<>();
        mutableList.add(item);

        Order order = Order.create("Alice", mutableList);
        assertEquals(1, order.getItems().size());

        mutableList.add(OrderItem.builder()
                .productId("sku-2")
                .productName("Keyboard")
                .quantity(3)
                .unitPrice(BigDecimal.ONE)
                .build());

        assertEquals(1, order.getItems().size());
    }
}
