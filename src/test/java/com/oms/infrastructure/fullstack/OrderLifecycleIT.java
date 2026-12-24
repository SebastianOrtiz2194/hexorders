package com.oms.infrastructure.fullstack;

import com.oms.infrastructure.config.KafkaConfig;
import com.oms.support.FullStackTest;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OrderLifecycleIT extends FullStackTest {

    private static final Duration EVENT_TIMEOUT = Duration.ofSeconds(20);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    @DisplayName("a new order reaches the cache through its event, before anyone reads it")
    void newOrder_isCachedFromItsEvent() throws Exception {
        String id = createOrder();

        assertThat(cachedStatusOnceStored(id)).isEqualTo("PENDING");
        assertThat(redis.getExpire(cacheKey(id))).isBetween(1L, Duration.ofHours(24).toSeconds());
    }

    @Test
    @DisplayName("creating an order publishes exactly one event, with the order ID as its key")
    void newOrder_publishesOneEventWithItsIdAsKey() throws Exception {
        String id = createOrder();
        cachedStatusOnceStored(id);

        List<ConsumerRecord<String, String>> events = eventsOf(id);

        assertThat(events).hasSize(1);
        JsonNode event = objectMapper.readTree(events.get(0).value());
        assertThat(event.get("orderId").asString()).isEqualTo(id);
        assertThat(event.get("status").asString()).isEqualTo("PENDING");
        assertThat(event.get("items")).hasSize(1);
    }

    @Test
    @DisplayName("after a status change, the next read returns the new status and caches it")
    void statusChange_isVisibleOnTheNextRead() throws Exception {
        String id = createOrder();
        cachedStatusOnceStored(id);

        confirm(id);

        assertThat(readStatus(id)).isEqualTo("CONFIRMED");
        assertThat(cachedStatusOnceStored(id)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("an event that arrives after a status change does not bring the old status back")
    void lateEvent_doesNotReplaceANewerOrder() throws Exception {
        String id = createOrder();
        cachedStatusOnceStored(id);
        ConsumerRecord<String, String> event = eventsOf(id).get(0);
        confirm(id);

        long offset = send(event.topic(), event.partition(), event.key(), event.value());
        await().atMost(EVENT_TIMEOUT).until(() -> committedOffset(event.partition()) > offset);

        assertThat(readStatus(id)).isEqualTo("CONFIRMED");
    }

    @Test
    @DisplayName("created orders, cache hits and cache misses are counted")
    void ordersAndCacheReads_areCounted() throws Exception {
        double placed = count("orders.placed");
        String id = createOrder();
        assertThat(count("orders.placed")).isEqualTo(placed + 1);

        cachedStatusOnceStored(id);
        double hits = count("orders.cache.reads", "result", "hit");
        readStatus(id);
        assertThat(count("orders.cache.reads", "result", "hit")).isEqualTo(hits + 1);

        redis.delete(cacheKey(id));
        double misses = count("orders.cache.reads", "result", "miss");
        readStatus(id);
        assertThat(count("orders.cache.reads", "result", "miss")).isEqualTo(misses + 1);
    }

    private double count(String counter, String... tags) {
        return meterRegistry.counter(counter, tags).count();
    }

    private void confirm(String id) throws Exception {
        mockMvc.perform(patch("/api/v1/orders/{id}/status", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"CONFIRMED\"}"))
                .andExpect(status().isOk());
    }

    private String readStatus(String id) throws Exception {
        String response = mockMvc.perform(get("/api/v1/orders/{id}", id))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("status").asString();
    }

    private static long committedOffset(int partition) throws Exception {
        OffsetAndMetadata committed = KafkaTestUtils.getCurrentOffset(
                KAFKA.getBootstrapServers(), "oms-consumer-group", KafkaConfig.ORDER_EVENTS_TOPIC, partition);
        return committed == null ? 0 : committed.offset();
    }

    private String createOrder() throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName": "Ada Lovelace", "items": [
                                  {"productId": "P-1", "productName": "Keyboard", "quantity": 2, "unitPrice": 150.00}
                                ]}"""))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("id").asString();
    }

    private String cachedStatusOnceStored(String id) throws Exception {
        String cached = await().atMost(EVENT_TIMEOUT)
                .until(() -> redis.opsForValue().get(cacheKey(id)), value -> value != null);
        return objectMapper.readTree(cached).get("status").asString();
    }

    private static String cacheKey(String id) {
        return "order:" + id;
    }

    private static List<ConsumerRecord<String, String>> eventsOf(String id) {
        return recordsOn(KafkaConfig.ORDER_EVENTS_TOPIC).stream()
                .filter(record -> id.equals(record.key()))
                .toList();
    }
}
