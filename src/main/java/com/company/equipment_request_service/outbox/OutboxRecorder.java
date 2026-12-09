package com.company.equipment_request_service.outbox;

import com.company.equipment_request_service.event.RequestStatusChangedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class OutboxRecorder {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OutboxRecorder(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }


     // Вызывается ВНУТРИ транзакции изменения статуса.
     // JdbcTemplate использует то же соединение, что и JPA,
     // поэтому запись попадает в ту же транзакцию.

    public void record(RequestStatusChangedEvent event) {
        final String json;
        try {
            json = mapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Не удалось сериализовать событие", e);
        }
        jdbc.update("""
                insert into event_outbox (event_id, request_id, event_type, schema_version, payload)
                values (?::uuid, ?, ?, ?, ?::jsonb)
                """,
                event.eventId(), event.requestId(), event.eventType(),
                event.schemaVersion(), json);
    }
}