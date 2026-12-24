package com.oms.domain.model;

import com.oms.domain.exception.InvalidOrderException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Getter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class Order {
    
    private UUID id;
    private String customerName;
    private List<OrderItem> items;
    private OrderStatus status;
    private BigDecimal totalAmount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long version;

    public static Order create(String customerName, List<OrderItem> items) {
        validateCustomerName(customerName);
        validateItems(items);

        List<OrderItem> defensiveItems = List.copyOf(items);
        BigDecimal total = calculateTotal(defensiveItems);
        LocalDateTime now = LocalDateTime.now();

        return Order.builder()
                .id(UUID.randomUUID())
                .customerName(customerName.trim())
                .items(defensiveItems)
                .status(OrderStatus.PENDING)
                .totalAmount(total)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private static void validateCustomerName(String customerName) {
        if (customerName == null || customerName.trim().isEmpty()) {
            throw new InvalidOrderException("Customer name cannot be empty");
        }
    }

    private static void validateItems(List<OrderItem> items) {
        if (items == null || items.isEmpty()) {
            throw new InvalidOrderException("Order must have at least one item");
        }
        items.forEach(OrderItem::validate);
    }

    private static BigDecimal calculateTotal(List<OrderItem> items) {
        return items.stream()
                .map(OrderItem::calculateSubtotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public void updateStatus(OrderStatus newStatus) {
        if (newStatus == null) {
            throw new InvalidOrderException("New status cannot be null");
        }
        if (!this.status.canTransitionTo(newStatus)) {
            throw new InvalidOrderException(String.format("Invalid status transition from %s to %s", this.status, newStatus));
        }
        
        this.status = newStatus;
        this.updatedAt = LocalDateTime.now();
    }
}
