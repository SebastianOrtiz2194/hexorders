package com.oms.infrastructure.adapter.output.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.application.port.output.OrderEventPublisherPort;
import com.oms.domain.event.OrderCreatedEvent;
import io.micrometer.tracing.TraceContext;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class OutboxOrderEventPublisher implements OrderEventPublisherPort {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;
    private final Tracer tracer;
    private final Propagator propagator;

    @Override
    public void publish(OrderCreatedEvent event) {
        jdbcClient.sql("INSERT INTO outbox_events (event_key, payload, traceparent) VALUES (:key, :payload, :traceparent)")
                .param("key", event.orderId().toString())
                .param("payload", toJson(event))
                .param("traceparent", currentTraceparent())
                .update();
    }

    private String currentTraceparent() {
        TraceContext context = tracer.currentTraceContext().context();
        Map<String, String> headers = new HashMap<>();
        if (context != null) {
            propagator.inject(context, headers, Map::put);
        }
        return headers.get(OutboxRelay.TRACEPARENT);
    }

    private String toJson(OrderCreatedEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot write the event of order " + event.orderId(), e);
        }
    }
}
