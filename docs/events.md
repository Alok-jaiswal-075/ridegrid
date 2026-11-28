# Events

The Kafka events RideGrid's services publish and consume. Events carry facts that already happened ("a trip was
requested", "a driver was assigned"). Commands that need an answer go over HTTP instead (see
[architecture.md](architecture.md#how-the-services-talk)). The record types live in `platform/contracts`.

- [Topics](#topics)
- [Delivery guarantees](#delivery-guarantees)
- [The envelope](#the-envelope)
- [Trip events](#trip-events)
- [Dispatch events](#dispatch-events)
- [Who consumes what](#who-consumes-what)
- [Failures and dead letters](#failures-and-dead-letters)
- [Looking at events](#looking-at-events)

## Topics

| Topic | Published by | Key | Partitions | Consumed by |
|---|---|---|---|---|
| `ridegrid.trip.events` | trip-service | trip id | 3 | dispatch-service, driver-service, notification-service |
| `ridegrid.dispatch.events` | dispatch-service | trip id | 3 | trip-service, notification-service |
| `<topic>.DLT` | the consumer's error handler | same as the original | | nobody: for a person to inspect |

The owning service declares its topic at startup. Locally each topic has one replica.

## Delivery guarantees

- **No event is lost between the database and Kafka.** A service never sends to Kafka in the middle of its work.
  It writes the event to an `outbox_events` table in the same transaction as the change the event describes, so
  both commit or neither does. A publisher thread then sends unpublished rows in the order they were written
  (every 200 ms, or straight away after a full batch) and marks each one sent. If Kafka is down, rows wait and
  the `ridegrid_outbox_lag_seconds` metric rises.
- **Events of one trip arrive in order.** Every event is keyed by trip id, so one trip's events share a partition.
  Within a service only one publisher is active at a time (it holds a PostgreSQL advisory lock), and it stops a
  batch at the first failure rather than skipping ahead, so the order in the table is the order on the topic.
- **Delivery is at least once, and applying is exactly once.** A consumer can see an event twice (a retry after a
  timeout, a rebalance). trip-service and dispatch-service record each event id they apply in a
  `processed_events` table, in the same transaction as the effect, and skip ids they've already seen.
  driver-service needs no table: the Redis script it runs only frees a driver who is still on that very trip, so a
  repeat changes nothing.
- **Producers** use `acks=all` and idempotence, so a retried send doesn't duplicate a record.

## The envelope

Every record's value is a JSON envelope, and its key is the envelope's `aggregateId` (the trip id):

```json
{
  "eventId": "9a7d6c1e-3b2f-4e5a-8c9d-0f1e2d3c4b5a",
  "eventType": "trip.requested",
  "eventVersion": 1,
  "occurredAt": "2026-11-28T11:05:18.402Z",
  "aggregateId": "0dd53f0c-6985-43cd-a264-42f220a5ebfa",
  "payload": { }
}
```

| Field | Meaning |
|---|---|
| `eventId` | Unique per event (the outbox row's id). What consumers deduplicate on |
| `eventType` | One of the types below. Decides the payload's shape |
| `eventVersion` | The payload's schema version, 1 for every type today |
| `occurredAt` | When the change committed (UTC) |
| `aggregateId` | The trip id, the same as the record key |

**Headers:** `event-type` (the same as `eventType`, so a tool can filter without parsing) and `traceparent` (W3C
trace context, so a trace continues from the request that caused the event through the consumer's work).

A consumer that meets an `eventType` it doesn't know logs it and moves on, so a producer can add a new type
before every consumer understands it.

## Trip events

Published by trip-service on every change of a trip's status. **Every `trip.*` event has the same payload**: the
whole trip as it is after the change. Consumers take what they need.

| Type | When |
|---|---|
| `trip.requested` | A rider requested a trip |
| `trip.driver-assigned` | trip-service applied `dispatch.driver-assigned` |
| `trip.driver-arrived` | The driver marked arrived |
| `trip.started` | The driver started the trip |
| `trip.completed` | The driver completed it |
| `trip.cancelled` | The rider, the driver or the stale-trip sweep cancelled it |
| `trip.unfulfilled` | trip-service applied `dispatch.failed` |

**Payload (`TripSnapshot`):**

```json
{
  "tripId": "0dd53f0c-6985-43cd-a264-42f220a5ebfa",
  "riderId": "6b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
  "driverId": "467f0260-1fde-4bc1-bc7c-38c09f11cd55",
  "status": "DRIVER_ASSIGNED",
  "pickup": { "lat": 12.975, "lng": 77.61 },
  "dropoff": { "lat": 12.9352, "lng": 77.6245 },
  "fare": { "amount": 13500, "currency": "INR" },
  "surgeMultiplier": 1.00,
  "driver": { "name": "Asha", "vehicle": "White Maruti Dzire · KA01AB1234" },
  "cancelledBy": null,
  "cancelReason": null
}
```

`driverId` and `driver` are null until a driver is assigned; `cancelledBy` (`RIDER`, `DRIVER` or `SYSTEM`) and
`cancelReason` are set only on `trip.cancelled`.

**One special case:** if a driver's acceptance reaches trip-service after the trip was already cancelled or
unfulfilled, trip-service doesn't assign them. It publishes the ending event again (`trip.cancelled` or
`trip.unfulfilled`) with that driver as `driverId`, because driver-service only frees a driver named in an ending
event, and that driver was already confirmed for the trip.

## Dispatch events

Published by dispatch-service as it looks for a driver.

| Type | When | Payload |
|---|---|---|
| `dispatch.offer-created` | A driver was held and offered the trip | `{offerId, tripId, driverId, riderId, pickup, dropoff, fare, distanceMeters, expiresAt}` |
| `dispatch.offer-expired` | Nobody answered in 15 s, or the hold was lost before the accept could confirm it | `{offerId, tripId, driverId, reason}`, reason `EXPIRED` or `HOLD_LOST` |
| `dispatch.offer-cancelled` | The rider cancelled while the offer was open | `{offerId, tripId, driverId, reason: "TRIP_CANCELLED"}` |
| `dispatch.driver-assigned` | A driver accepted, and driver-service confirmed the hold | `{tripId, riderId, offerId, driverId, driver: {name, vehicle}}` |
| `dispatch.failed` | No driver within the limits (5 rounds or 90 s) | `{tripId, riderId, reason}`, reason `MAX_ATTEMPTS` or `MAX_SEARCH_TIME` |

`distanceMeters` is from the driver to the pickup. A declined offer publishes nothing: dispatch moves straight to
the next driver, and nobody else needs to know.

## Who consumes what

| Consumer (group) | Events it acts on | What it does |
|---|---|---|
| dispatch-service (`dispatch-service`) | `trip.requested` | Creates the trip's dispatch job (once, whatever the deliveries) and runs the first search round |
| | `trip.cancelled` | Stops the search; an open offer becomes cancelled and its driver is released |
| driver-service (`driver-service`) | `trip.completed`, `trip.cancelled`, `trip.unfulfilled` with a `driverId` | Frees that driver if they are still on that trip: AVAILABLE if online and fresh, otherwise OFFLINE |
| trip-service (`trip-service`) | `dispatch.driver-assigned` | Assigns the driver if the trip is still REQUESTED (see the special case above otherwise) |
| | `dispatch.failed` | Ends the trip as UNFULFILLED |
| notification-service (`notification-<random>`) | every trip event | `trip.updated` on the stream of the rider, and of the driver once there is one |
| | `dispatch.offer-created` | `offer.created` on the offered driver's stream |
| | `dispatch.offer-expired`, `dispatch.offer-cancelled` | `offer.closed` on that driver's stream |

Each notification-service instance has its own consumer group and starts from the latest offset. Every instance
sees every event and pushes it to the users connected to that instance; an event from before it started is of
no use to a live stream. The other groups start from the earliest offset, so a service that starts late still
reads what it missed.

## Failures and dead letters

- A listener that throws is retried 3 times, waiting 500 ms, then 1 s, then 2 s.
- After that, or straight away for a record that can't be parsed, the record goes to `<topic>.DLT` with its key
  and the error in its headers, and the partition moves on. One bad record never blocks the trips behind it.
- Old rows are cleaned up hourly: published outbox rows after 7 days, processed-event ids after 14 days (longer
  than Kafka keeps the records, so a replay can't slip past the check).

## Looking at events

With the stack running (`make up`):

```bash
# Follow every trip event, with keys and headers
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic ridegrid.trip.events --property print.key=true --property print.headers=true

# What ended up in a dead-letter topic
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 \
  --topic ridegrid.trip.events.DLT --from-beginning --property print.headers=true
```

With `make observe`, Jaeger shows each event's publish and consume as spans inside the trace of the request that
caused it.
