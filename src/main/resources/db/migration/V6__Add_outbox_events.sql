-- Events wait here until Kafka has them. They are written in the same transaction
-- as the order, so an order never exists without its event or the other way round.
CREATE TABLE outbox_events (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_key VARCHAR(255) NOT NULL,
    payload TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT now()
);
