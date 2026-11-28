# Architecture

RideGrid is six Spring Boot services behind one gateway. A rider asks for a quote and requests a trip. A
dispatcher offers the trip to the nearest free driver, one driver at a time, until one accepts. The trip then
runs to completion, and both sides see every change live over Server-Sent Events.

This page explains how the pieces fit together and why they are built the way they are. The HTTP API is in
[api.md](api.md) and the Kafka events in [events.md](events.md).

- [Services](#services)
- [How the services talk](#how-the-services-talk)
- [One trip, end to end](#one-trip-end-to-end)
- [State machines](#state-machines)
- [Dispatch](#dispatch)
- [Live driver state in Redis](#live-driver-state-in-redis)
- [Keeping data consistent](#keeping-data-consistent)
- [When things go wrong](#when-things-go-wrong)
- [Security](#security)
- [Observability](#observability)
- [Running it](#running-it)

## Services

```mermaid
flowchart LR
    apps([Rider and driver apps]) -->|HTTP and SSE| gw[api-gateway]
    gw --> identity[identity-service]
    gw --> driver[driver-service]
    gw --> trip[trip-service]
    gw --> dispatch[dispatch-service]
    gw --> notification[notification-service]
    dispatch -->|HTTP: nearby, hold, confirm, release| driver
    trip -->|trip.events| kafka[(Kafka)]
    dispatch -->|dispatch.events| kafka
    kafka -->|trip.events| dispatch
    kafka -->|trip.events| driver
    kafka -->|dispatch.events| trip
    kafka -->|all events| notification
    identity --- pg[(PostgreSQL: a database per service)]
    driver --- pg
    trip --- pg
    dispatch --- pg
    gw --- redis[(Redis)]
    driver --- redis
    trip --- redis
```

| Service | Owns | Storage |
|---|---|---|
| `api-gateway` | The only public entry point: routing, token checks, rate limits per user, request ids | Redis (rate-limit buckets) |
| `identity-service` | Users and passwords, RS256 access tokens, the public key set (JWKS) | PostgreSQL `identity` |
| `driver-service` | Vehicle profiles; each driver's live position and availability; holds for offers; liveness | PostgreSQL `driver` (profiles), Redis (live state) |
| `trip-service` | Fare quotes, the trip lifecycle, trip history | PostgreSQL `trip`, Redis (quotes, idempotency keys) |
| `dispatch-service` | The matching loop: dispatch jobs, offers, timeouts, retries | PostgreSQL `dispatch` |
| `notification-service` | Live update streams to riders and drivers | In memory only |

Four shared libraries live in `platform/`. They hold infrastructure only; no service's business logic lives
there:

| Library | What it holds |
|---|---|
| `platform/contracts` | The event envelope, the payload records, event type and topic names. Plain Java |
| `platform/security` | Roles, token claim names and the claim checks, shared by the reactive gateway and the servlet services |
| `platform/web` | Problem Details errors, request ids in logs, resource-server defaults, the `/internal` token filter |
| `platform/messaging` | The transactional outbox, the inbox, Kafka retries and dead letters, the shared tables' migration |

## How the services talk

- **A command that needs an answer now goes over HTTP.** Only one service calls another: dispatch asks
  driver-service for nearby drivers, to hold one, to confirm a hold and to release it. Calls have a 1 s connect
  and 2 s read timeout, and reads are retried once.
- **A fact that already happened goes over Kafka as an event:** a trip was requested, an offer was created, a
  driver was assigned. Every event's key is the trip id, so all the events of one trip land in one partition and
  every consumer sees them in order.
- **No shared databases.** Each service owns its schema and nobody else reads it. A service that needs another's
  data either receives it in an event (dispatch gets the pickup and fare from `trip.requested`) or asks for it
  (dispatch reads the driver's name and car from driver-service when the driver accepts).
- **Internal endpoints** live under `/internal/**`, need a shared `X-Internal-Token` header, and are never routed
  by the gateway: from outside they answer 404.

## One trip, end to end

```mermaid
sequenceDiagram
    autonumber
    participant R as Rider app
    participant D as Driver app
    participant T as trip-service
    participant K as Kafka
    participant DS as dispatch-service
    participant DR as driver-service
    participant N as notification-service
    Note over R,N: All app calls go through api-gateway, left out here
    D->>DR: go online, then send a location every 3 s
    R->>T: POST /api/trips/quotes
    T-->>R: quote, price held for 2 minutes
    R->>T: POST /api/trips with the quote and an Idempotency-Key
    T->>T: one transaction: trip REQUESTED and outbox row trip.requested
    T-->>R: 201 Trip
    T->>K: outbox publisher sends trip.requested
    K->>DS: trip.requested
    DS->>DR: nearby drivers within 3 km
    DS->>DR: hold the nearest (hold.lua)
    DS->>DS: one transaction: offer PENDING and outbox row dispatch.offer-created
    DS->>K: dispatch.offer-created
    K->>N: dispatch.offer-created
    N-->>D: SSE offer.created
    D->>DS: accept, within 15 s
    DS->>DR: confirm the hold (confirm.lua): driver ON_TRIP
    DS->>K: dispatch.driver-assigned
    K->>T: dispatch.driver-assigned: trip DRIVER_ASSIGNED
    T->>K: trip.driver-assigned
    K->>N: trip.driver-assigned
    N-->>R: SSE trip.updated, with the driver and car
    D->>T: arrived, start, complete
    T->>K: trip.driver-arrived, trip.started, trip.completed
    K->>DR: trip.completed: driver AVAILABLE again
    K->>N: every trip event
    N-->>R: SSE trip.updated for each step
```

If the driver declines or doesn't answer within 15 s, dispatch releases the hold and offers the trip to the next
driver. If nobody can be found, the trip ends as UNFULFILLED and the rider is told.

## State machines

**A trip** (in trip-service; each move is a method on the `Trip` entity, and an illegal one is a 409):

```mermaid
stateDiagram-v2
    [*] --> REQUESTED: rider requests
    REQUESTED --> DRIVER_ASSIGNED: a driver accepted
    REQUESTED --> UNFULFILLED: dispatch gave up
    REQUESTED --> CANCELLED: rider cancels
    DRIVER_ASSIGNED --> DRIVER_ARRIVED: driver arrived
    DRIVER_ASSIGNED --> CANCELLED: rider or driver cancels
    DRIVER_ARRIVED --> IN_PROGRESS: driver starts
    DRIVER_ARRIVED --> CANCELLED: rider or driver cancels
    IN_PROGRESS --> COMPLETED: driver completes
    COMPLETED --> [*]
    CANCELLED --> [*]
    UNFULFILLED --> [*]
```

A trip in progress can only be completed. A sweep cancels trips that stop moving: REQUESTED for over 10 minutes
(only possible if dispatch is down, since dispatch gives up within 90 s), or assigned or arrived for over 30
minutes.

**A driver** (in Redis; each move is one Lua script):

```mermaid
stateDiagram-v2
    [*] --> OFFLINE
    OFFLINE --> AVAILABLE: goes online
    AVAILABLE --> OFFLINE: goes offline, or silent for 60 s
    AVAILABLE --> HELD: held for an offer
    HELD --> AVAILABLE: declined, expired, or the hold deadline passed
    HELD --> OFFLINE: goes offline, or silent for 60 s
    HELD --> ON_TRIP: accepted (the hold is confirmed)
    ON_TRIP --> AVAILABLE: the trip ended and the driver is still online
    ON_TRIP --> OFFLINE: the trip ended and the driver is gone
```

A driver who goes offline during a trip stays ON_TRIP (the trip still owns them) but leaves the map.

**A dispatch job** (one per trip, in dispatch-service): SEARCHING while it looks for a driver, OFFERING while one
offer is open, back to SEARCHING after a decline or an expiry, then ASSIGNED, FAILED (no driver within the
limits) or CANCELLED (the rider cancelled).

## Dispatch

The matching loop runs one round at a time for each trip. A round starts when `trip.requested` arrives, after a
decline or an expiry, or from the retry sweep.

1. **Give up** after 5 rounds or 90 s: the job fails and `dispatch.failed` tells trip-service to end the trip.
2. **Search** with a radius that widens by round: 3, 3, 5, 5 and 8 km. driver-service returns up to 10
   available, recently seen drivers, nearest first, minus anyone already offered this trip.
3. **Hold** the nearest candidate with an atomic Lua script that only succeeds if the driver is still available
   and pinged within the last 60 s. If that driver was just taken by another dispatcher, try the next one.
4. **Record the offer** in one transaction with its outbox event. The transaction first re-checks the job's
   version, so a round that lost a race with another worker releases its driver and stops.
5. **No driver held:** wait 3 s and try again with the next round's radius.

The hold happens before the offer row is written, so a crash in between could leave a driver held with no
offer. Every hold therefore has a deadline (the offer's 15 s plus 5 s of grace), and a sweep in driver-service
releases holds past it.

**Accepting** locks the offer row (`SELECT ... FOR UPDATE`), checks it is still open, confirms the hold in
driver-service while holding the lock, and then marks the offer ACCEPTED and the job ASSIGNED, with
`dispatch.driver-assigned` in the same transaction.

**Expiry** runs every second: `SELECT ... WHERE status = 'PENDING' AND expires_at < now() FOR UPDATE SKIP LOCKED`.
Several dispatch instances can sweep at once, and each takes different rows. An accept and an expiry of the same
offer contend for the same row lock, so exactly one of them wins, whichever order they arrive in.

## Live driver state in Redis

Positions change every few seconds, and holds must be atomic, so live driver state lives in Redis rather than
PostgreSQL. The keys share the hash tag `{drv}`, so every script touches a single slot and would still work on a
Redis cluster.

| Key | Type | Holds |
|---|---|---|
| `rg:{drv}:geo:available` | GEO | Drivers who are AVAILABLE and fresh. The only index dispatch searches |
| `rg:{drv}:geo:online` | GEO | The last position of every online driver, in any state |
| `rg:{drv}:seen` | sorted set | Each driver's last ping time |
| `rg:{drv}:state` | hash | `AVAILABLE`, `HELD:<offerId>:<tripId>` or `ON_TRIP:<tripId>`; no entry means offline |
| `rg:{drv}:holds` | sorted set | Each hold's deadline, for the safety-net sweep |

Every change of state is one Lua script that reads, checks and writes in a single step (compare-and-set). Holding
checks `AVAILABLE`; confirming checks `HELD` by that very offer; ending a trip checks `ON_TRIP` for that very trip.
A late or repeated message therefore can't move a driver who has already moved on. The scripts read the clock
with Redis `TIME`, so every instance agrees on what "60 s ago" means.

## Keeping data consistent

| Problem | Mechanism |
|---|---|
| A state change is committed but its event never reaches Kafka (or the reverse) | **Transactional outbox:** the event is written to an `outbox_events` table in the same transaction as the change. A publisher sends unpublished rows in order and marks them sent. One publisher per service is active at a time (a PostgreSQL advisory lock), which keeps the order |
| Kafka delivers an event twice | **Inbox:** trip and dispatch record each applied event id in `processed_events` in the same transaction as the effect, and skip ids they've seen. driver-service needs none: its scripts are compare-and-set, so a repeat changes nothing |
| A driver offered or assigned two trips | The hold and confirm scripts (above) |
| A rider with two active trips | A partial unique index: `UNIQUE (rider_id) WHERE status IN (the active statuses)`. Two simultaneous requests can't both commit |
| A retried request creates a second trip | An `Idempotency-Key` reserved in Redis with `SET NX` before the work. A repeat gets the first trip back |
| Two writers change one trip at once | Optimistic locking (`@Version`). The loser gets 409 `CONCURRENT_UPDATE` |
| Two open offers for one trip, or the same driver offered one trip twice | Partial unique indexes on `offers` |
| The rider cancels just as a driver accepts | trip-service ignores the late assignment, and announces the cancellation again naming that driver, so driver-service frees them |
| A malformed event | It goes straight to the topic's dead-letter topic (`.DLT`), and the partition keeps flowing. Other failures are retried 3 times first |

## When things go wrong

| Case | What happens |
|---|---|
| Two dispatchers try to hold the same driver | The hold script lets exactly one win; the other moves to its next candidate |
| The driver accepts just as the offer expires | The accept's row lock and the sweep's `SKIP LOCKED` give exactly one outcome |
| The rider cancels while an offer is open | The job and the offer are cancelled, the hold is released, and the driver's stream gets `offer.closed` |
| The driver's app dies during an offer | The offer expires after 15 s and the next driver is tried. The liveness sweep takes the driver off the map after 60 s |
| dispatch crashes after holding a driver | The hold's deadline passes and driver-service's sweep releases the driver |
| Kafka is down when a trip is requested | The trip and its outbox row commit anyway. The publisher retries until Kafka is back, and the outbox lag metric shows the delay |
| driver-service is down | Search rounds wait 3 s and try again without counting against the limit. An accept answers 503 and the offer stays open, so the driver can retry |
| No driver nearby | Five rounds with a widening radius, within 90 s, then UNFULFILLED, and the rider is told |
| A service container is recreated on a new address | The gateway looks service names up again at least every 10 s |

## Security

- **Tokens:** identity-service signs RS256 access tokens (one hour) with claims for the user id, role, name and
  issuer. The private key is a mounted file; the public half is served as a JWK set.
- **Checked twice:** the gateway validates every token against that key set before routing, and each service
  validates it again, so a service is never safe only because of where it sits in the network.
- **Roles** (`RIDER`, `DRIVER`, `ADMIN`) map to Spring Security authorities and are checked on each endpoint. A
  user who isn't part of a trip gets 404 for it, the same as for an id that doesn't exist.
- **Logins don't reveal accounts:** an unknown email and a wrong password get the same answer after the same
  amount of BCrypt work.
- **Rate limits** at the gateway, per user (or per address for anonymous calls), as token buckets in Redis: 20
  requests per second by default, 1 per second for login, 5 per second for location pings. If Redis is down,
  requests pass rather than fail.
- **Event streams:** a browser `EventSource` can't set headers, so the stream endpoint alone also accepts the
  token as `?access_token=`.
- **Internal endpoints** need a shared token and are blocked at the gateway.

## Observability

- **Metrics:** every service exposes Prometheus metrics: the standard HTTP, JVM and Kafka ones, plus RideGrid's
  own: time to assign (with histogram buckets), offers by outcome, drivers by state, trip events, outbox lag and
  open event streams. The gateway serves them on a management port that isn't published.
- **Traces:** OpenTelemetry follows a request from the gateway into the service, through the outbox (the trace
  context is saved with the event and continued when it's sent) and Kafka, and into the HTTP calls dispatch makes.
  Log lines carry the trace id and the request id.
- **Locally:** `make observe` starts Prometheus, Grafana (with a provisioned RideGrid dashboard as its home page)
  and Jaeger next to the stack.

## Running it

`docker-compose.yml` runs the whole system on one machine: PostgreSQL (one database and user per service, created
by an init script), Redis, Kafka in KRaft mode, and the six services built from one Dockerfile. Only the gateway
is published (port 8000), plus PostgreSQL, Redis and Kafka on 127.0.0.1 for tools. Each service is limited to
512 MB, and the stack needs about 3.5 GB in all. Every database schema is created by Flyway migrations when its
service starts.

The commands are in the [README](../README.md#run-it-locally).
