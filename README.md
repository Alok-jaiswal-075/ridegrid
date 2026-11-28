# RideGrid

[![CI](https://github.com/Alok-jaiswal-075/ridegrid/actions/workflows/ci.yml/badge.svg)](https://github.com/Alok-jaiswal-075/ridegrid/actions/workflows/ci.yml)

A ride-hailing backend. Riders get a fare quote and request a trip. A dispatcher offers the trip to the nearest
available driver, one driver at a time with a 15-second window to answer, widening the search until someone accepts.
The trip then runs to completion, and riders and drivers see every step live over Server-Sent Events.

Six Spring Boot services on Java 25, with PostgreSQL, Redis and Kafka, all runnable on a laptop with one command.

**Built with** Java 25, Spring Boot 4.1, Spring Cloud Gateway, PostgreSQL 17 with Flyway, Redis 8, Kafka 4.1
(KRaft), Micrometer and OpenTelemetry, Prometheus, Grafana and Jaeger, Testcontainers, Docker Compose and GitHub
Actions.

**More detail:** [architecture](docs/architecture.md) (how it fits together, and why), the [HTTP API](docs/api.md),
and the [Kafka events](docs/events.md).

## What it guarantees

| Guarantee | How |
|---|---|
| A driver is never offered two trips at once, or assigned twice | Every change to a driver's live state is one atomic Redis Lua script that checks before it writes (compare-and-set) |
| A rider never has two active trips | A partial unique index in PostgreSQL, so even two requests at the same instant can't both succeed |
| A retried trip request creates one trip | An `Idempotency-Key` reserved in Redis with `SET NX` |
| No event is lost between the database and Kafka, and none is applied twice | A transactional outbox on the producer side, an inbox table (or idempotent scripts) on the consumer side |
| A driver whose app died is never matched | The hold script refuses drivers silent for over 60 s, and a sweep takes them off the map |
| An unanswered offer moves on after 15 s, safely across instances | Offer expiry with `FOR UPDATE SKIP LOCKED`; accept locks the same row, so accept and expiry can't both win |
| Every trip ends | Five search rounds or 90 s, then the trip is unfulfilled; a sweep cancels trips that stop moving |

Each of these is covered by tests, most of them integration tests against real PostgreSQL, Redis and Kafka, and the
races by concurrency tests (for example 20 threads holding one driver, exactly one wins).

## Architecture

```mermaid
flowchart LR
    clients([Rider and driver apps]) -->|HTTPS, SSE| gw[api-gateway]
    gw --> identity[identity-service]
    gw --> driver[driver-service]
    gw --> trip[trip-service]
    gw --> dispatch[dispatch-service]
    gw --> notification[notification-service]
    dispatch -->|HTTP: nearby, hold, confirm| driver
    trip -->|trip.events| kafka[(Kafka)]
    dispatch -->|dispatch.events| kafka
    kafka -->|trip.events| dispatch
    kafka -->|trip.events| driver
    kafka -->|dispatch.events| trip
    kafka -->|all events| notification
```

| Service | Responsibility | Storage |
|---|---|---|
| `api-gateway` | The only public entry: routing, token checks, rate limits per user, request ids | Redis |
| `identity-service` | Sign-up, login, RS256 access tokens and the public JWK set | PostgreSQL |
| `driver-service` | Vehicle profiles, live location and availability, holds for offers, liveness sweeps | PostgreSQL, Redis |
| `trip-service` | Fare quotes with a two-minute price lock, the trip lifecycle, history | PostgreSQL, Redis |
| `dispatch-service` | The matching loop: offers, timeouts, retries with a widening radius | PostgreSQL |
| `notification-service` | Live updates over SSE to the riders and drivers concerned | in memory |

Each service owns its database. Commands that need an answer now go over HTTP (dispatch asking driver-service to hold
a driver); facts that already happened go over Kafka as events keyed by trip id, so all of a trip's events stay in
order. Every service checks the JWT itself as well as the gateway, and service-to-service endpoints under
`/internal` accept only a shared internal token and are never routed by the gateway. The state machines, the
matching loop and the failure cases are in [docs/architecture.md](docs/architecture.md).

## The happy path

1. The rider asks for a quote, and the price is held for two minutes.
2. The rider requests the trip with that quote and an idempotency key. trip-service saves the trip and a
   `trip.requested` event in one transaction.
3. dispatch-service picks the event up, asks driver-service for available drivers nearby, and holds the nearest one
   (an atomic Lua script). It records the offer and publishes `dispatch.offer-created`.
4. notification-service pushes the offer to the driver's stream. The driver accepts within 15 s.
5. dispatch-service confirms the hold, and publishes `dispatch.driver-assigned`. trip-service assigns the driver and
   the rider's stream shows who is coming, in which car.
6. The driver marks arrived, start and complete. Each step is a `trip.*` event, and the last one frees the driver for
   the next trip.

If the driver doesn't answer, the offer expires and the next driver is asked, up to five rounds as the search widens
from 3 to 8 km. After that, or after 90 s, the trip ends as unfulfilled and the rider is told.

## Design decisions

| Decision | Why | Rather than |
|---|---|---|
| Live driver state in Redis, each change one Lua script | Positions change every 3 s, and a hold must check and write in one step. A script does both atomically, in one round trip, with no lock held | A row per driver in PostgreSQL (a write per ping, and lock contention on holds) |
| One offer at a time, nearest driver first, 15 s each | The rider gets the closest driver, and no driver is shown a trip someone else already took | Offering to several drivers and taking the first yes (wasted offers and a race on every trip) |
| A transactional outbox, one publisher per service | The event commits with the change and goes out in order, with no distributed transaction | Sending to Kafka after the commit (lost if the service dies in between) |
| Events keyed by trip id | One trip's events share a partition, so every consumer sees them in order | Random keys (a cancel could overtake the request it cancels) |
| HTTP from dispatch to driver-service | Dispatch can't make an offer until it knows the hold worked | An event (there would be no answer to wait for) |
| Server-Sent Events for live updates | One-way updates over plain HTTP, through the gateway, with reconnects built into browsers | WebSockets (two-way, not needed) or polling |
| Tokens checked at the gateway and again in each service | No service trusts a request because of where it came from | Checking only at the gateway |
| A database per service | Each service changes its schema alone; data moves in events or by asking | One shared database |

## Run it locally

You need JDK 25, Docker with Compose v2, `make`, `openssl`, and `jq` for the smoke test. The whole stack needs about
3.5 GB of free memory.

```bash
make env      # create .env with random secrets (once)
make keys     # create the token signing key pair in deploy/secrets (once)
make up       # build the jars, start everything, and wait until it is healthy
make smoke    # run the happy path above through the gateway
make down     # stop (make reset also deletes the data)
```

`make` alone lists every target. `make observe` is `make up` plus the monitoring tools (below), and `make sim`
runs the load simulator.

The gateway listens on `http://localhost:8000`; nothing else is published except PostgreSQL (5433), Redis (6380) and
Kafka (29092) on 127.0.0.1, for tools. `make infra` starts only those three, for running a service from an IDE.

`make smoke` prints each step and how long dispatch took, for example:

```
  the offer reaches the driver's stream               ok  (599 ms after the request)
  driver accepts                                      ok  (assigned 1313 ms after the request)
```

To try things by hand, the `http/` folder has request files for IntelliJ's HTTP client or VS Code's REST Client:
sign-up and login, a driver's shift, a trip, offers, and what the gateway refuses. To watch live updates from a
shell:

```bash
curl -N http://localhost:8000/api/notifications/stream -H "Authorization: Bearer $TOKEN"
```

## Observability

```bash
make observe   # the stack plus Prometheus, Grafana and Jaeger, with traces sent to Jaeger (about 0.6 GB more)
```

- **Grafana** at `http://localhost:3000` opens on the RideGrid dashboard: trips per minute, time to assign (p50 and
  p95), offers by outcome, drivers by state, requests and latency per service, outbox and Kafka consumer lag, and
  open event streams. Anyone on the machine can view it; `admin`/`admin` can edit.
- **Jaeger** at `http://localhost:16686`: a trip request is one trace, from the gateway through trip-service, the
  outbox and Kafka into dispatch-service and its calls to driver-service, and on to notification-service.
- **Prometheus** at `http://localhost:9090` scrapes every service every 5 s.
- Every log line carries the trace id and the request id, so the logs of one request are one `grep` away.

## Tests

```bash
make verify   # unit tests, then the integration tests (Testcontainers starts PostgreSQL, Redis and Kafka)
```

- Unit tests for the rules: the trip state machine (every action from every status), fares, routing of
  notifications, token claims.
- Integration tests for everything that touches infrastructure: every Lua script's paths, the outbox and inbox,
  dead-letter handling, idempotent requests, the gateway's security and rate limits, SSE over a real socket.
- Concurrency tests for the races: drivers held by many dispatchers at once, two requests from one rider, accept
  racing the expiry sweep (in both orders), two matching rounds for one trip.
- `make smoke` for the whole system, end to end.

CI runs `./mvnw verify` on every push, then starts the whole stack from nothing and runs `make smoke` against it.

## Load test

`tools/simulator` plays drivers and riders through the gateway, using the same API calls and live streams as the
apps would. Drivers save a car, go online, ping their location every 3 s and drive around Bengaluru. They answer
each offer after 1-4 s (85 % accept), then drive to the pickup, start, drive to the dropoff and complete. Riders
request 1-4 km trips at random intervals and cancel 5 % of them if no driver comes within a few seconds.

```bash
make up
make sim ARGS="--drivers=50 --riders=20 --duration=5m"
```

One run of that command, on 2026-11-28:

| | |
|---|---|
| Simulated | 50 drivers and 20 riders requesting trips for 5 minutes, cars at 10× speed |
| Trips requested | 52: 50 completed, 2 cancelled by the rider while waiting, 0 unfulfilled |
| Assigned a driver | 50 of 50 (100 %) |
| Time to assign | p50 3.3 s, p95 10.6 s, p99 15.9 s |
| Offers | 61, 1.17 per trip: 50 accepted, 9 declined, 2 closed when their rider cancelled |
| Location pings | about 16 per second into driver-service |
| Failed calls | 0 |

How to read it:

- **Time to assign is what the rider sees:** from `POST /api/trips` to `DRIVER_ASSIGNED` arriving on the rider's
  stream. It includes each simulated driver's 1-4 s before answering, and a second offer when the first driver
  declined. dispatch-service's own histogram (`ridegrid_dispatch_time_to_assign_seconds`) agreed: p50 about 3.0 s,
  p95 about 11 s.
- **The slow trips were waiting for supply, not for the system.** 50 drivers spread over about 325 km², many of
  them on trips, so a pickup often had no free driver within 3 km. Dispatch then searches again every 3 s with a
  wider radius (3, 3, 5, 5, 8 km). The slowest trip got its only offer after four empty rounds.
- **Everything ran on one laptop:** 4 cores and 11 GB of memory, with nine containers and the simulator, and swap
  full during the run. The test shows the system behaving correctly under concurrent use. It is not a capacity
  limit.

The simulator also prints its progress every 30 s and writes every trip to `tools/simulator/out/run-*.csv`. Its
other options (`--speed`, `--accept-rate`, `--trips-per-rider-per-hour`, `--cancel-rate`, `--base-url`) and their
defaults are in `tools/simulator/src/main/resources/application.yaml`.

## Repository layout

```
platform/contracts      event envelope, payload records, event types and topic names
platform/security       token rules shared by the gateway and the services
platform/web            Problem Details errors, request ids, resource-server security defaults
platform/messaging      transactional outbox, inbox, event codec, Kafka retries and dead letters
services/               the six services
tools/simulator         the load simulator (make sim)
docs/                   architecture, HTTP API and events
deploy/                 the services' Dockerfile, the PostgreSQL init script, Prometheus and Grafana settings
scripts/                env and key generation, the smoke test
http/                   request files for manual testing
docker-compose.yml      the local stack
```

## Not in scope

Payments, ratings, chat, turn-by-turn routing (distances are straight lines times a road factor) and any app
frontend. RideGrid is the backend those apps would call.
