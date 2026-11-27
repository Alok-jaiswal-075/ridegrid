-- When the rider requested the trip (the trip.requested event's occurredAt), so time-to-assign measures what the
-- rider waited, including the trip outbox and Kafka, not only dispatch's own part.
ALTER TABLE dispatch_jobs ADD COLUMN requested_at timestamptz;
UPDATE dispatch_jobs SET requested_at = created_at;
ALTER TABLE dispatch_jobs ALTER COLUMN requested_at SET NOT NULL;
