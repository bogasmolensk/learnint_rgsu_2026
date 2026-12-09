package com.company.equipment_request_service.event;

import java.time.Instant;
import java.util.UUID;


 // Контракт события об изменении статуса заявки. Версия формата: 1.
 // Несовместимые изменения — только с поднятием schemaVersion.

public record RequestStatusChangedEvent(
        int schemaVersion,
        UUID eventId,
        String eventType,
        Long requestId,
        Long authorId,
        String previousStatus,
        String newStatus,
        Instant occurredAt,
        int attempt
) {
    public static final int CURRENT_VERSION = 1;

    public static RequestStatusChangedEvent of(Long requestId,
                                               Long authorId,
                                               String previousStatus,
                                               String newStatus) {
        return new RequestStatusChangedEvent(
                CURRENT_VERSION,
                UUID.randomUUID(),
                "REQUEST_" + newStatus,
                requestId,
                authorId,
                previousStatus,
                newStatus,
                Instant.now(),
                0
        );
    }
}