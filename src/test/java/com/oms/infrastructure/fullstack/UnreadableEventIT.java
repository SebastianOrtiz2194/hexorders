package com.oms.infrastructure.fullstack;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.infrastructure.config.KafkaConfig;
import com.oms.support.FullStackTest;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.Map;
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
        sendToEveryPartition(unreadable);

        String id = createOrder();

        await().atMost(TIMEOUT).until(() -> Boolean.TRUE.equals(redis.hasKey("order:" + id)));
        await().atMost(TIMEOUT).untilAsserted(() ->
                assertThat(recordsOn(KafkaConfig.ORDER_EVENTS_DLT))
                        .filteredOn(record -> unreadable.equals(record.value()))
                        .hasSize(3));
    }

    private static void sendToEveryPartition(String value) {
        Map<String, Object> properties = Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        try (var producer = new KafkaProducer<>(properties, new StringSerializer(), new StringSerializer())) {
            for (int partition = 0; partition < 3; partition++) {
                producer.send(new ProducerRecord<>(KafkaConfig.ORDER_EVENTS_TOPIC, partition, null, value));
            }
        }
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
