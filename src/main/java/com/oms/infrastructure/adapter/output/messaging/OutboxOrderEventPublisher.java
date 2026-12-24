package com.oms.infrastructure.adapter.output.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.application.port.output.OrderEventPublisherPort;
import com.oms.domain.event.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class OutboxOrderEventPublisher implements OrderEventPublisherPort {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    @Override
    public void publish(OrderCreatedEvent event) {
        jdbcClient.sql("INSERT INTO outbox_events (event_key, payload) VALUES (:key, :payload)")
                .param("key", event.orderId().toString())
                .param("payload", toJson(event))
                .update();
    }

    private String toJson(OrderCreatedEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write the event of order " + event.orderId(), e);
        }
    }
}
