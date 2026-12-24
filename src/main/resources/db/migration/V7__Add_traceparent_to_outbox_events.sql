-- The W3C trace of the request that created the event, so that whoever processes
-- the event continues the same trace. Empty when the request was not traced.
ALTER TABLE outbox_events ADD COLUMN traceparent VARCHAR(255);
