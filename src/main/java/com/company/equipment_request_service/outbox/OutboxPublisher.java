package com.company.equipment_request_service.outbox;

import com.company.equipment_request_service.event.EventTransport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;

@Component
public class OutboxPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private static final int BATCH = 20;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final EventTransport transport;

    public OutboxPublisher(JdbcTemplate jdbc, TransactionTemplate tx, EventTransport transport) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.transport = transport;
    }

    // После аварийного завершения могли остаться строки "в работе" — возвращаем в очередь
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInFlight() {
        int restored = jdbc.update("update event_outbox set status = 'NEW' where status = 'SENDING'");
        if (restored > 0) {
            log.warn("Возвращено в очередь незавершённых событий: {}", restored);
        }
    }

    @Scheduled(
            fixedDelayString = "${app.outbox.delay-ms:1000}",
            initialDelayString = "${app.outbox.initial-delay-ms:1000}"
    )
    public void tick() {
        List<Map<String, Object>> batch = tx.execute(status -> jdbc.queryForList("""
                update event_outbox set status = 'SENDING'
                where id in (
                    select id from event_outbox
                    where status = 'NEW' and next_attempt_at <= now()
                    order by id
                    limit ?
                    for update skip locked
                )
                returning id, event_id, request_id, payload
                """, BATCH));

        if (batch == null || batch.isEmpty()) {
            return;
        }

        for (Map<String, Object> row : batch) {
            long id = ((Number) row.get("id")).longValue();
            Object eventId = row.get("event_id");
            Object requestId = row.get("request_id");
            String payload = String.valueOf(row.get("payload"));
            try {
                transport.publish(String.valueOf(requestId), payload);
                tx.executeWithoutResult(s -> jdbc.update(
                        "update event_outbox set status='SENT', sent_at=now(), last_error=null where id=?", id));
                log.info("Событие отправлено transport={} eventId={} requestId={}",
                        transport.name(), eventId, requestId);
            } catch (Exception ex) {
                tx.executeWithoutResult(s -> jdbc.update("""
                        update event_outbox
                        set status = 'NEW',
                            attempts = attempts + 1,
                            last_error = ?,
                            next_attempt_at = now() + (interval '1 second' * least(power(2, attempts + 1), 60))
                        where id = ?
                        """, ex.getMessage(), id));
                log.warn("Не удалось отправить событие transport={} eventId={} requestId={}: {}",
                        transport.name(), eventId, requestId, ex.getMessage());
                jdbc.update("update event_outbox set status='NEW' where status='SENDING'");
                break;
            }
        }
    }
}