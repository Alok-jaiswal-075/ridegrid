-- One dispatch job per trip: the search for its driver.
CREATE TABLE dispatch_jobs (
    trip_id         uuid          PRIMARY KEY,
    rider_id        uuid          NOT NULL,
    pickup_lat      double precision NOT NULL,
    pickup_lng      double precision NOT NULL,
    -- Copied from trip.requested, so an offer can show the driver the whole trip
    dropoff_lat     double precision NOT NULL,
    dropoff_lng     double precision NOT NULL,
    fare_amount     bigint        NOT NULL,
    fare_currency   varchar(3)    NOT NULL,
    status          varchar(12)   NOT NULL,
    -- Search rounds so far; each round widens the radius
    attempts        int           NOT NULL,
    -- When SEARCHING: the earliest time a worker may run the next round (a retry delay, or a claim on the job)
    next_attempt_at timestamptz,
    created_at      timestamptz   NOT NULL,
    updated_at      timestamptz   NOT NULL,
    version         bigint        NOT NULL,
    CONSTRAINT dispatch_jobs_status_known CHECK (status IN ('SEARCHING', 'OFFERING', 'ASSIGNED', 'FAILED', 'CANCELLED'))
);

-- The retry sweep: searching jobs whose next round is due
CREATE INDEX dispatch_jobs_due_idx ON dispatch_jobs (next_attempt_at) WHERE status = 'SEARCHING';

-- One offer of a trip to one driver.
CREATE TABLE offers (
    id              uuid          PRIMARY KEY,
    trip_id         uuid          NOT NULL REFERENCES dispatch_jobs (trip_id),
    driver_id       uuid          NOT NULL,
    status          varchar(10)   NOT NULL,
    distance_meters int           NOT NULL,
    created_at      timestamptz   NOT NULL,
    expires_at      timestamptz   NOT NULL,
    responded_at    timestamptz,
    CONSTRAINT offers_status_known CHECK (status IN ('PENDING', 'ACCEPTED', 'DECLINED', 'EXPIRED', 'CANCELLED')),
    -- A driver is never offered the same trip twice
    CONSTRAINT offers_trip_driver_key UNIQUE (trip_id, driver_id)
);

-- At most one open offer per trip, enforced by the database
CREATE UNIQUE INDEX offers_one_pending_per_trip ON offers (trip_id) WHERE status = 'PENDING';

-- The expiry sweep: open offers past their deadline
CREATE INDEX offers_pending_expiry_idx ON offers (expires_at) WHERE status = 'PENDING';

-- A driver's current offer
CREATE INDEX offers_pending_driver_idx ON offers (driver_id) WHERE status = 'PENDING';
