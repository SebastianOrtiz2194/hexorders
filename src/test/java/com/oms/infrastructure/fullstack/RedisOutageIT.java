package com.oms.infrastructure.fullstack;

import com.oms.support.FullStackTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class RedisOutageIT extends FullStackTest {

    private static final int REDIS_PORT = 6379;

    // Stopping the shared Redis would break the other tests.
    private static final GenericContainer<?> OWN_REDIS =
            new GenericContainer<>("redis:7-alpine").withExposedPorts(REDIS_PORT);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void useOwnRedis(DynamicPropertyRegistry registry) {
        OWN_REDIS.start();
        // The URL wins over the host and port of the shared Redis.
        registry.add("spring.data.redis.url",
                () -> "redis://" + OWN_REDIS.getHost() + ":" + OWN_REDIS.getMappedPort(REDIS_PORT));
        // The events belong to the consumer of the other tests, which uses the shared Redis.
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
    }

    @Test
    @DisplayName("orders are read and updated without a wait while Redis is down")
    void ordersKeepWorking_whileRedisIsDown() throws Exception {
        String id = call(post("/api/v1/orders"), """
                {"customerName": "Ada Lovelace", "items": [
                  {"productId": "P-1", "productName": "Keyboard", "quantity": 1, "unitPrice": 10}
                ]}""").get("id").asString();
        String url = "/api/v1/orders/" + id;
        call(get(url), "");
        assertThat(OWN_REDIS.execInContainer("redis-cli", "exists", "order:" + id).getStdout()).startsWith("1");

        OWN_REDIS.stop();
        Instant start = Instant.now();
        JsonNode read = call(get(url), "");
        call(patch(url + "/status"), "{\"status\": \"CONFIRMED\"}");
        JsonNode readAgain = call(get(url), "");

        assertThat(read.get("status").asString()).isEqualTo("PENDING");
        assertThat(readAgain.get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(2));
    }

    private JsonNode call(MockHttpServletRequestBuilder request, String json) throws Exception {
        var response = mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(json))
                .andReturn().getResponse();
        assertThat(response.getStatus()).isBetween(200, 201);
        return objectMapper.readTree(response.getContentAsString());
    }
}
