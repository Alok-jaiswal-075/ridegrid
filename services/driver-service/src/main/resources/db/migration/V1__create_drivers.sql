-- A driver's profile. The live state (location, availability, holds) is in Redis, not here.
CREATE TABLE drivers (
    id            uuid        PRIMARY KEY,                 -- the identity-service user id
    display_name  varchar(80) NOT NULL,
    vehicle_make  varchar(40) NOT NULL,
    vehicle_model varchar(40) NOT NULL,
    vehicle_color varchar(40) NOT NULL,
    plate_number  varchar(16) NOT NULL,                    -- upper case, no spaces or dashes
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL,
    version       bigint      NOT NULL,
    -- The name is referenced in code: a violation means another driver registered this plate
    CONSTRAINT drivers_plate_number_key UNIQUE (plate_number)
);
