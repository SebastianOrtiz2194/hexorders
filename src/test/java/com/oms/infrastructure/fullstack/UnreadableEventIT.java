package com.oms.infrastructure.fullstack;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.infrastructure.config.KafkaConfig;
import com.oms.support.FullStackTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class UnreadableEventIT extends FullStackTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redis;

    @Test
    @DisplayName("an unreadable message goes to the dead-letter topic unchanged, and later events are still processed")
    void unreadableMessage_isSetAsideWithoutBlockingTheTopic() throws Exception {
        String unreadable = "not json " + UUID.randomUUID();
        for (int partition = 0; partition < 3; partition++) {
            send(KafkaConfig.ORDER_EVENTS_TOPIC, partition, null, unreadable);
        }

        String id = createOrder();

        await().atMost(TIMEOUT).until(() -> Boolean.TRUE.equals(redis.hasKey("order:" + id)));
        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(recordsOn(KafkaConfig.ORDER_EVENTS_DLT))
                        .filteredOn(record -> unreadable.equals(record.value()))
                        .hasSize(3));
    }

    private String createOrder() throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName": "Ada Lovelace", "items": [
                                  {"productId": "P-1", "productName": "Keyboard", "quantity": 1, "unitPrice": 10}
                                ]}"""))
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").asText();
    }
}
