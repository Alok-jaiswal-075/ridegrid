# RideGrid

[![CI](https://github.com/Alok-jaiswal-075/ridegrid/actions/workflows/ci.yml/badge.svg)](https://github.com/Alok-jaiswal-075/ridegrid/actions/workflows/ci.yml)

A ride-hailing backend. Riders get a fare quote and request a trip. A dispatcher offers the trip to nearby drivers one
at a time, a driver accepts, and the trip runs to completion with live updates over Server-Sent Events.

> **Status: in development.** The shared foundation is in place: event contracts, web and security defaults, the
> transactional outbox and inbox, local infrastructure and CI. The services are being added one at a time.

## Services

| Service | Responsibility | Storage |
|---|---|---|
| `api-gateway` | Routing, JWT validation, per-user rate limits, request ids | Redis |
| `identity-service` | Sign-up, login, RS256 access tokens, JWKS | PostgreSQL |
| `driver-service` | Vehicle profiles, live location, availability, holds | PostgreSQL, Redis (GEO + Lua) |
| `trip-service` | Fare quotes, trips and their lifecycle, history | PostgreSQL, Redis |
| `dispatch-service` | Offers to the nearest driver, timeouts, retries | PostgreSQL |
| `notification-service` | Live updates to riders and drivers over SSE | in memory |

Services own their data (a database per service) and talk over HTTP for commands that need an answer now, and over
Kafka for events. Events leave each service through a transactional outbox and are applied once by consumers through
an inbox table.

## Tech stack

| Area | Choice |
|---|---|
| Language and framework | Java 25, Spring Boot 4.1, Spring Cloud Gateway |
| Data | PostgreSQL 17 with Flyway, Redis 8 |
| Messaging | Kafka 4.1 (KRaft) |
| Security | OAuth2 resource servers, RS256 JWTs |
| Testing | JUnit 5, AssertJ, Testcontainers |
| Build and run | Maven (multi-module), Docker Compose, GitHub Actions |

## Run it locally

You need JDK 25, Docker with Compose v2, `make` and `openssl`.

```bash
make env      # create .env with random secrets (once)
make infra    # start PostgreSQL, Redis and Kafka, and wait until they are healthy
make verify   # build everything and run the unit and integration tests
make down     # stop the containers (make reset also deletes their data)
```

Run `make` to see every target. Host ports are deliberately non-default: PostgreSQL on 5433, Redis on 6380 and Kafka
on 29092, all bound to 127.0.0.1.

## Repository layout

```
platform/contracts    event envelope, payload records, event types and topic names
platform/web          Problem Details errors, request ids, resource-server security
platform/messaging    transactional outbox, inbox, event codec, Kafka error handling
deploy/               Dockerfile for the services, PostgreSQL init script
scripts/              helper scripts used by the Makefile
docker-compose.yml    the local stack
```
