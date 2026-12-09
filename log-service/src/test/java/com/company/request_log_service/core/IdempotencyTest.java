package com.company.request_log_service.core;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "app.events.transport=kafka",
        "app.events.topic-auto-create=false",
        "app.events.listener-auto-startup=false",
        "app.mail.enabled=false"
})
class IdempotencyTest {

    static final PostgreSQLContainer<?> PG = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        PG.start();
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", PG::getJdbcUrl);
        registry.add("spring.datasource.username", PG::getUsername);
        registry.add("spring.datasource.password", PG::getPassword);
    }

    @Autowired EventProcessor processor;
    @Autowired JdbcTemplate jdbc;

    private String event(String eventId) {
        return """
                {"schemaVersion":1,"eventId":"%s","eventType":"REQUEST_APPROVED",
                 "requestId":123,"authorId":5,"previousStatus":"UNDER_REVIEW",
                 "newStatus":"APPROVED","occurredAt":"2026-12-04T12:00:00Z","attempt":0}
                """.formatted(eventId);
    }

    @Test
    void duplicateDelivery_createsOnlyOneLetter() {
        String id = "11111111-1111-1111-1111-111111111111";

        assertThat(processor.handle(event(id), "kafka").created()).isTrue();
        assertThat(processor.handle(event(id), "kafka").created()).isFalse();

        assertThat(jdbc.queryForObject(
                "select count(*) from decision_log where request_id = 123", Integer.class)).isEqualTo(1);
    }

    @Test
    void brokenMessage_isNonRetryable() {
        assertThatThrownBy(() -> processor.handle("{not json", "kafka"))
                .isInstanceOf(NonRetryableException.class);

        assertThatThrownBy(() -> processor.handle(
                event("22222222-2222-2222-2222-222222222222")
                        .replace("\"schemaVersion\":1", "\"schemaVersion\":99"), "kafka"))
                .isInstanceOf(NonRetryableException.class);
    }
}