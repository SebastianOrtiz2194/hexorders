package com.oms.infrastructure.adapter.input.rest;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Data Transfer Objects (DTOs) specifically tailored for REST requests and responses.
 * These structures isolate the domain from infrastructure presentation concerns.
 */
public class OrderDTOs {

    /**
     * ISO-8601 local date-time, always with three fraction digits. Without a fixed pattern the
     * precision depends on the source: the JVM clock has nanoseconds, PostgreSQL microseconds.
     */
    private static final String DATE_TIME_PATTERN = "uuuu-MM-dd'T'HH:mm:ss.SSS";

    // OpenAPI "date-time" requires a UTC offset (RFC 3339), which these values do not carry.
    // Used together with implementation = String.class: with type = "string",
    // springdoc 2.5.0 still documented these LocalDateTime fields as "date-time".
    private static final String DATE_TIME_FORMAT = "date-time-local";
    private static final String DATE_TIME_EXAMPLE = "2026-04-10T11:48:26.261";

    /**
     * Inbound Payload (Creation Request). Implements validations precisely at the 'boundary' 
     * to outright reject malformed anomalies prior to interacting with internal Domain validators.
     */
    public record CreateOrderRequest(
            @NotBlank(message = "Customer name is mandatory")
            String customerName,

            @NotEmpty(message = "The order cannot be empty")
            List<OrderItemRequest> items
    ) {}

    public record OrderItemRequest(
            @NotBlank(message = "Product ID cannot be blank") String productId,
            @NotBlank(message = "Product name cannot be blank") String productName,
            @Positive(message = "Quantity must be strictly positive") int quantity,
            @NotNull @Positive(message = "Unit price must be strictly positive") BigDecimal unitPrice
    ) {}

    public record UpdateStatusRequest(
            @NotBlank(message = "The new target status is mandatory")
            String status
    ) {}

    /**
     * Outbound Payload (Response). Ensures internal domain modeling or underlying 
     * technical database attributes are willfully abstracted from the API consumer.
     */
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

    /**
     * Structure tailored for paginated API responses.
     */
    public record PagedResponse<T>(
            List<T> content,
            int currentPage,
            int totalPages,
            long totalElements
    ) {}
}
