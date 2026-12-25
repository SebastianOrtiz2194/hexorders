package com.oms.support;

import org.springframework.test.context.DynamicPropertyRegistry;

public final class TestSwitches {

    private static final String ONE_HOUR_MS = "3600000";

    private TestSwitches() {
    }

    public static void disableKafka(DynamicPropertyRegistry registry) {
        registry.add("spring.kafka.listener.auto-startup", () -> "false");
        registry.add("spring.kafka.admin.auto-create", () -> "false");
    }

    public static void runOutboxRelayOnlyAtStartup(DynamicPropertyRegistry registry) {
        registry.add("oms.outbox.poll-interval-ms", () -> ONE_HOUR_MS);
    }
}
