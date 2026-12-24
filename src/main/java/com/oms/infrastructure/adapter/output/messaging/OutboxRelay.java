package com.oms.infrastructure.adapter.output.messaging;

import com.oms.infrastructure.config.KafkaConfig;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutionException;

/**
 * Moves events from the outbox table to Kafka. An event is deleted only after Kafka confirms it,
 * so a crash in between sends it twice, never zero times: consumers must accept duplicates.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxRelay {

    static final String TRACEPARENT = "traceparent";

    private static final int BATCH_SIZE = 100;

    private final JdbcClient jdbcClient;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final MeterRegistry meterRegistry;

    @PostConstruct
    void measureWaitingEvents() {
        Gauge.builder("orders.events.waiting", this, OutboxRelay::countWaitingEvents)
                .description("Events in the outbox. It grows while Kafka is down")
                .register(meterRegistry);
    }

    private double countWaitingEvents() {
        return jdbcClient.sql("SELECT count(*) FROM outbox_events").query(Long.class).single();
    }

    @Scheduled(fixedDelayString = "${oms.outbox.poll-interval-ms}")
    @Transactional
    public void sendPendingEvents() {
        // SKIP LOCKED lets several instances run the relay without sending the same event.
        List<OutboxEvent> pending = jdbcClient.sql("""
                        SELECT id, event_key, payload, traceparent FROM outbox_events
                        ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED""")
                .param("limit", BATCH_SIZE)
                .query(OutboxEvent.class)
                .list();

        // Stop at the first failure: the broker is likely down and each attempt waits for a timeout.
        List<Long> sent = pending.stream().takeWhile(this::send).map(OutboxEvent::id).toList();

        if (!sent.isEmpty()) {
            jdbcClient.sql("DELETE FROM outbox_events WHERE id IN (:ids)").param("ids", sent).update();
        }
    }

    private boolean send(OutboxEvent event) {
        try {
            kafkaTemplate.send(toRecord(event)).get();
            countSend("success");
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | KafkaException e) {
            log.warn("Kafka did not accept the event of order {}. It stays in the outbox: {}",
                    event.eventKey(), NestedExceptionUtils.getMostSpecificCause(e).toString());
            countSend("failure");
            return false;
        }
    }

    private void countSend(String result) {
        meterRegistry.counter("orders.events.sent", "result", result).increment();
    }

    private static ProducerRecord<String, Object> toRecord(OutboxEvent event) {
        ProducerRecord<String, Object> message = new ProducerRecord<>(KafkaConfig.ORDER_EVENTS_TOPIC,
                event.eventKey(), event.payload().getBytes(StandardCharsets.UTF_8));
        if (event.traceparent() != null) {
            message.headers().add(TRACEPARENT, event.traceparent().getBytes(StandardCharsets.UTF_8));
        }
        return message;
    }

    private record OutboxEvent(long id, String eventKey, String payload, String traceparent) {
    }
}
