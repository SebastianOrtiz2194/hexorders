package com.oms.domain.model;

import com.oms.domain.exception.InvalidOrderException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderItem {

    private static final int MAX_PRICE_DECIMALS = 2;

    private String productId;
    private String productName;
    private Integer quantity;
    private BigDecimal unitPrice;

    public void validate() {
        if (productId == null || productId.trim().isEmpty()) {
            throw new InvalidOrderException("Product ID cannot be blank");
        }
        if (productName == null || productName.isBlank()) {
            throw new InvalidOrderException("Product name cannot be blank");
        }
        if (quantity == null || quantity <= 0) {
            throw new InvalidOrderException("Quantity must be strictly positive");
        }
        if (unitPrice == null || unitPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new InvalidOrderException("Unit price must be strictly positive");
        }
        if (unitPrice.stripTrailingZeros().scale() > MAX_PRICE_DECIMALS) {
            throw new InvalidOrderException("Unit price cannot have more than " + MAX_PRICE_DECIMALS + " decimals");
        }
    }

    public BigDecimal calculateSubtotal() {
        if (unitPrice == null || quantity == null) {
            throw new IllegalStateException("Cannot calculate subtotal for an unvalidated item");
        }
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
