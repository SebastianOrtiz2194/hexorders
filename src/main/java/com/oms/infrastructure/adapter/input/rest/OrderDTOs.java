package com.oms.infrastructure.adapter.input.rest;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public class OrderDTOs {

    private static final String DATE_TIME_PATTERN = "uuuu-MM-dd'T'HH:mm:ss.SSS";

    // springdoc documents a LocalDateTime as "date-time", which promises a UTC offset that the API
    // does not send. Only implementation = String.class makes it use this format instead.
    private static final String DATE_TIME_FORMAT = "date-time-local";
    private static final String DATE_TIME_EXAMPLE = "2026-04-10T11:48:26.261";

    public record CreateOrderRequest(
            @NotBlank(message = "Customer name is mandatory")
            @Size(max = 255, message = "Customer name cannot exceed {max} characters")
            String customerName,

            @NotEmpty(message = "The order cannot be empty")
            @Size(max = 100, message = "The order cannot have more than {max} items")
            List<@NotNull(message = "Item cannot be null") @Valid OrderItemRequest> items
    ) {}

    public record OrderItemRequest(
            @NotBlank(message = "Product ID cannot be blank")
            @Size(max = 255, message = "Product ID cannot exceed {max} characters")
            String productId,

            @NotBlank(message = "Product name cannot be blank")
            @Size(max = 255, message = "Product name cannot exceed {max} characters")
            String productName,

            @Positive(message = "Quantity must be strictly positive")
            @Max(value = 1_000_000, message = "Quantity cannot exceed {value}")
            int quantity,

            @NotNull(message = "Unit price is mandatory")
            @Positive(message = "Unit price must be strictly positive")
            @Digits(integer = 8, fraction = 2, message = "Unit price can have up to {integer} digits and {fraction} decimals")
            BigDecimal unitPrice
    ) {}

    public record UpdateStatusRequest(
            @NotBlank(message = "The new target status is mandatory")
            String status
    ) {}

    public record OrderResponse(
            String id,
            String customerName,
            List<OrderItemResponse> items,
            String status,
            BigDecimal totalAmount,
            @JsonFormat(pattern = DATE_TIME_PATTERN)
            @Schema(implementation = String.class, format = DATE_TIME_FORMAT, example = DATE_TIME_EXAMPLE)
            LocalDateTime createdAt,
            @JsonFormat(pattern = DATE_TIME_PATTERN)
            @Schema(implementation = String.class, format = DATE_TIME_FORMAT, example = DATE_TIME_EXAMPLE)
            LocalDateTime updatedAt
    ) {}

    public record OrderItemResponse(
            String productId,
            String productName,
            int quantity,
            BigDecimal unitPrice
    ) {}

    public record PagedResponse<T>(
            List<T> content,
            int currentPage,
            int totalPages,
            long totalElements
    ) {}
}
