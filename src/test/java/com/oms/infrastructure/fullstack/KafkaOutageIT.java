package com.oms.infrastructure.fullstack;

import com.oms.support.FullStackTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(OutputCaptureExtension.class)
class KafkaOutageIT extends FullStackTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    @DisplayName("orders are accepted while Kafka is down, and their events arrive once it is back")
    void orderCreatedDuringAnOutage_isDeliveredAfterwards(CapturedOutput output) throws Exception {
        String id;
        KAFKA.getDockerClient().pauseContainerCmd(KAFKA.getContainerId()).exec();
        try {
            Instant start = Instant.now();
            id = createOrder();

            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(3));
            await().atMost(Duration.ofSeconds(30))
                    .until(() -> output.getOut().contains("Kafka did not accept the event of order " + id));
            assertThat(waitingEvents(id)).isEqualTo(1);
            assertThat(meterRegistry.get("orders.events.sent").tag("result", "failure").counter().count()).isPositive();
            assertThat(meterRegistry.get("orders.events.waiting").gauge().value()).isPositive();
        } finally {
            KAFKA.getDockerClient().unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }

        await().atMost(Duration.ofSeconds(40)).until(() -> Boolean.TRUE.equals(redis.hasKey("order:" + id)));
        await().atMost(Duration.ofSeconds(20)).until(() -> waitingEvents(id) == 0);
    }

    private long waitingEvents(String id) {
        return jdbcClient.sql("SELECT count(*) FROM outbox_events WHERE event_key = :id")
                .param("id", id).query(Long.class).single();
    }

    private String createOrder() throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName": "Ada Lovelace", "items": [
                                  {"productId": "P-1", "productName": "Keyboard", "quantity": 1, "unitPrice": 10}
                                ]}"""))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").asString();
    }
}
