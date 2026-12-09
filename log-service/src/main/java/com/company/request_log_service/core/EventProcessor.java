package com.company.request_log_service.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Service
public class EventProcessor {

    private static final Logger log = LoggerFactory.getLogger(EventProcessor.class);
    private static final int SUPPORTED_VERSION = 1;

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public EventProcessor(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public record Result(boolean created, UUID eventId, Long requestId, String letter) {}

    @Transactional
    public Result handle(String json, String transport) {
        final JsonNode node;
        try {
            node = mapper.readTree(json);
        } catch (Exception e) {
            throw new NonRetryableException("Сообщение не является JSON: " + e.getMessage());
        }

        int version = node.path("schemaVersion").asInt(0);
        if (version != SUPPORTED_VERSION) {
            throw new NonRetryableException("Неподдерживаемая версия формата: " + version);
        }

        UUID eventId;
        long requestId;
        String newStatus;
        Instant occurredAt;
        try {
            eventId = UUID.fromString(node.path("eventId").asText());
            requestId = node.path("requestId").asLong();
            newStatus = node.path("newStatus").asText();
            occurredAt = Instant.parse(node.path("occurredAt").asText());
            if (requestId <= 0 || newStatus.isBlank()) {
                throw new IllegalArgumentException("пустые обязательные поля");
            }
        } catch (Exception e) {
            throw new NonRetryableException("Некорректное событие: " + e.getMessage());
        }

        Long authorId = node.hasNonNull("authorId") ? node.get("authorId").asLong() : null;
        String previousStatus = node.path("previousStatus").asText(null);
        String eventType = node.path("eventType").asText("REQUEST_" + newStatus);

        int inserted = jdbc.update("""
                insert into processed_event (event_id, event_type, request_id, transport)
                values (?::uuid, ?, ?, ?)
                on conflict (event_id) do nothing
                """, eventId, eventType, requestId, transport);

        if (inserted == 0) {
            log.info("Дубликат пропущен eventId={} requestId={} transport={}", eventId, requestId, transport);
            return new Result(false, eventId, requestId, null);
        }

        String decision = decision(newStatus);
        String letter = "Заявка №%d: %s → %s. Решение: %s."
                .formatted(requestId, previousStatus, newStatus, decision);

        jdbc.update("""
                insert into decision_log
                    (event_id, request_id, author_id, previous_status, new_status, decision, letter_text, occurred_at)
                values (?::uuid, ?, ?, ?, ?, ?, ?, ?)
                """, eventId, requestId, authorId, previousStatus, newStatus,
                decision, letter, Timestamp.from(occurredAt));

        log.info("Письмо записано eventId={} requestId={} transport={}", eventId, requestId, transport);
        return new Result(true, eventId, requestId, letter);
    }

    private String decision(String status) {
        return switch (status) {
            case "APPROVED" -> "одобрена";
            case "REJECTED" -> "отклонена";
            case "CANCELLED" -> "отменена";
            case "UNDER_REVIEW" -> "на рассмотрении";
            default -> status;
        };
    }
}