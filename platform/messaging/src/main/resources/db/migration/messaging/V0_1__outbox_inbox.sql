-- Shared messaging tables, shipped by ridegrid-messaging and applied in each service's own database.
-- Version 0.1 sorts before every service migration (V1, V2, ...), so a service can keep adding migrations
-- without Flyway finding a pending version lower than one it has already applied.

-- Transactional outbox: rows are written in the same transaction as the state change they announce,
-- then a single active publisher sends them to Kafka in position order.
CREATE TABLE outbox_events (
    position     bigint GENERATED ALWAYS AS IDENTITY,
    id           uuid         PRIMARY KEY,           -- also the eventId inside the envelope
    aggregate_id varchar(64)  NOT NULL,              -- the Kafka record key
    topic        varchar(100) NOT NULL,
    event_type   varchar(60)  NOT NULL,
    payload      jsonb        NOT NULL,              -- the whole envelope, sent as the record value
    traceparent  varchar(64),
    created_at   timestamptz  NOT NULL,
    published_at timestamptz,
    attempts     int          NOT NULL DEFAULT 0,
    last_error   varchar(500)
);

-- The publisher's query: the oldest unpublished rows first. Stays small because published rows drop out.
CREATE INDEX outbox_events_unpublished_idx ON outbox_events (position) WHERE published_at IS NULL;

-- Inbox: one row per event a consumer has applied, written in the same transaction as the effect,
-- so a redelivered event is recognised and skipped.
CREATE TABLE processed_events (
    consumer     varchar(60) NOT NULL,
    event_id     uuid        NOT NULL,
    processed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (consumer, event_id)
);
