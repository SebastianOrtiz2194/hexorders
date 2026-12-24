package com.oms.infrastructure.fullstack;

import com.oms.support.FullStackTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.test.context.support.WithAnonymousUser;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WithAnonymousUser
class ActuatorAccessIT extends FullStackTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("without a login, health only says whether the service is up")
    void health_withoutLogin_hidesItsDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    @DisplayName("with a login, health shows the database and the cache")
    void health_withLogin_showsItsDetails() throws Exception {
        mockMvc.perform(get("/actuator/health").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.db.status").value("UP"))
                .andExpect(jsonPath("$.components.redis.status").value("UP"));
    }

    @Test
    @DisplayName("metrics need a login")
    void metrics_needALogin() throws Exception {
        mockMvc.perform(get("/actuator/prometheus")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("admin", "wrong")))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("admin", "admin123")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("health checks and the outbox relay leave no trace")
    void backgroundWork_isNotObserved() throws Exception {
        mockMvc.perform(get("/api/v1/orders")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());

        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("admin", "admin123")))
                .andExpect(content().string(containsString("http_server_requests")))
                .andExpect(content().string(not(containsString("uri=\"/actuator/health\""))))
                .andExpect(content().string(not(containsString("tasks_scheduled_execution"))));
    }

    @Test
    @DisplayName("Prometheus reads the order metrics by the names in the README")
    void orderMetrics_haveTheDocumentedNames() throws Exception {
        mockMvc.perform(get("/actuator/prometheus").with(httpBasic("admin", "admin123")))
                .andExpect(content().string(containsString("\norders_placed_total ")))
                .andExpect(content().string(containsString("\norders_events_waiting ")));
    }
}
