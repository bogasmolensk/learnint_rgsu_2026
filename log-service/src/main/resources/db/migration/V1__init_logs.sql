CREATE TABLE processed_event (
                                 event_id     UUID PRIMARY KEY,
                                 event_type   VARCHAR(64) NOT NULL,
                                 request_id   BIGINT      NOT NULL,
                                 transport    VARCHAR(16) NOT NULL,
                                 processed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE decision_log (
                              id              BIGSERIAL PRIMARY KEY,
                              event_id        UUID        NOT NULL UNIQUE,
                              request_id      BIGINT      NOT NULL,
                              author_id       BIGINT,
                              previous_status VARCHAR(32),
                              new_status      VARCHAR(32) NOT NULL,
                              decision        VARCHAR(32) NOT NULL,
                              letter_text     TEXT        NOT NULL,
                              occurred_at     TIMESTAMPTZ NOT NULL,
                              received_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_decision_log_request ON decision_log (request_id);