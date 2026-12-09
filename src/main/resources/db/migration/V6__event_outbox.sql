CREATE TABLE event_outbox (
                              id              BIGSERIAL PRIMARY KEY,
                              event_id        UUID        NOT NULL UNIQUE,
                              request_id      BIGINT      NOT NULL REFERENCES equipment_requests(id),
                              event_type      VARCHAR(64) NOT NULL,
                              schema_version  INT         NOT NULL DEFAULT 1,
                              payload         JSONB       NOT NULL,
                              status          VARCHAR(16) NOT NULL DEFAULT 'NEW',
                              attempts        INT         NOT NULL DEFAULT 0,
                              next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                              created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
                              sent_at         TIMESTAMPTZ,
                              last_error      TEXT
);

CREATE INDEX idx_outbox_pending ON event_outbox (status, next_attempt_at);