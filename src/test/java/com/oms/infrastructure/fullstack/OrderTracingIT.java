package com.oms.infrastructure.fullstack;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.oms.support.FullStackTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@ExtendWith(OutputCaptureExtension.class)
class OrderTracingIT extends FullStackTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("the event of an order is processed in the trace of the request that created it")
    void event_continuesTheTraceOfItsRequest(CapturedOutput output) throws Exception {
        String response = mockMvc.perform(post("/api/v1/orders")
                        .header("traceparent", "00-" + TRACE_ID + "-00f067aa0ba902b7-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName": "Ada Lovelace", "items": [
                                  {"productId": "P-1", "productName": "Keyboard", "quantity": 1, "unitPrice": 10}
                                ]}"""))
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(response).get("id").asText();

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() ->
                assertThat(output.getOut().lines())
                        .filteredOn(line -> line.contains("KAFKA CONSUMER") && line.contains(id))
                        .singleElement().asString().contains(TRACE_ID));
    }
}
