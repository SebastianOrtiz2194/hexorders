package com.oms.infrastructure.adapter.input.kafka;

import com.oms.application.port.output.OrderCachePort;
import com.oms.domain.event.OrderCreatedEvent;
import com.oms.domain.model.Order;
import com.oms.domain.model.OrderItem;
import com.oms.domain.model.OrderStatus;
import com.oms.infrastructure.config.KafkaConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.List;

@Component
@Slf4j
@RequiredArgsConstructor
public class OrderEventConsumer {

    private final OrderCachePort cachePort;

    @KafkaListener(topics = KafkaConfig.ORDER_EVENTS_TOPIC, groupId = "oms-consumer-group")
    public void consumeOrderCreated(@Payload OrderCreatedEvent event) {
        if (event == null) {
            log.warn("|| KAFKA CONSUMER || -> Received null event payload. Skipping.");
            return;
        }

        if (event.orderId() == null || event.customerName() == null || event.status() == null) {
            log.warn("|| KAFKA CONSUMER || -> Received event with missing required fields. Skipping.");
            return;
        }

        log.info("|| KAFKA CONSUMER || -> Event received processing Order ID: {}", event.orderId());

        OrderStatus status;
        try {
            status = OrderStatus.valueOf(event.status());
        } catch (IllegalArgumentException e) {
            log.error("|| KAFKA CONSUMER || -> Invalid status received in event: {}. Skipping.", event.status());
            return;
        }

        cachePort.saveUnlessOlder(toOrder(event, status));
        log.info("|| KAFKA CONSUMER || -> Target Cache was Pre-Warmed correctly.");
    }

    private static Order toOrder(OrderCreatedEvent event, OrderStatus status) {
        List<OrderItem> items = event.items() == null ? Collections.emptyList() : event.items().stream()
                .map(item -> OrderItem.builder()
                        .productId(item.productId())
                        .productName(item.productName())
                        .quantity(item.quantity())
                        .unitPrice(item.unitPrice())
                        .build())
                .toList();

        return Order.builder()
                .id(event.orderId())
                .customerName(event.customerName())
                .status(status)
                .totalAmount(event.totalAmount())
                .createdAt(event.createdAt())
                .updatedAt(event.updatedAt())
                .version(event.version())
                .items(items)
                .build();
    }
}
