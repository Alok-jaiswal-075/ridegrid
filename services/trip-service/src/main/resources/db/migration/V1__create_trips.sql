-- One row per trip, from request to its end. Money is in minor units (paise).
CREATE TABLE trips (
    id               uuid          PRIMARY KEY,
    rider_id         uuid          NOT NULL,
    driver_id        uuid,
    status           varchar(20)   NOT NULL,
    pickup_lat       double precision NOT NULL,
    pickup_lng       double precision NOT NULL,
    dropoff_lat      double precision NOT NULL,
    dropoff_lng      double precision NOT NULL,
    distance_meters  int           NOT NULL,
    duration_seconds int           NOT NULL,
    fare_amount      bigint        NOT NULL,
    currency         varchar(3)    NOT NULL,
    surge_multiplier numeric(3, 2) NOT NULL,
    -- Who and what was assigned, copied at assignment so history doesn't depend on driver-service later
    driver_name      varchar(80),
    vehicle_summary  varchar(120),
    requested_at     timestamptz   NOT NULL,
    assigned_at      timestamptz,
    arrived_at       timestamptz,
    started_at       timestamptz,
    completed_at     timestamptz,
    ended_at         timestamptz,
    cancel_reason    varchar(200),
    cancelled_by     varchar(10),
    version          bigint        NOT NULL,
    created_at       timestamptz   NOT NULL,
    updated_at       timestamptz   NOT NULL,
    CONSTRAINT trips_status_known CHECK (status IN
        ('REQUESTED', 'DRIVER_ASSIGNED', 'DRIVER_ARRIVED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED', 'UNFULFILLED')),
    CONSTRAINT trips_cancelled_by_known CHECK (cancelled_by IN ('RIDER', 'DRIVER', 'SYSTEM')),
    CONSTRAINT trips_fare_not_negative CHECK (fare_amount >= 0)
);

-- History pages, newest first, for riders and drivers
CREATE INDEX trips_rider_history_idx ON trips (rider_id, requested_at DESC);
CREATE INDEX trips_driver_history_idx ON trips (driver_id, requested_at DESC) WHERE driver_id IS NOT NULL;

-- The stale-trip sweep looks for trips sitting in one status for too long
CREATE INDEX trips_status_updated_idx ON trips (status, updated_at);

-- One active trip per rider, enforced by the database, so two concurrent requests can't both win.
-- The name is referenced in code: a violation means the rider already has an active trip.
CREATE UNIQUE INDEX trips_one_active_per_rider ON trips (rider_id)
    WHERE status IN ('REQUESTED', 'DRIVER_ASSIGNED', 'DRIVER_ARRIVED', 'IN_PROGRESS');
