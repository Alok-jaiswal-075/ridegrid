# HTTP API

Every public endpoint, as the gateway serves it at `http://localhost:8000`. The design behind it is in
[architecture.md](architecture.md); the Kafka events are in [events.md](events.md). The `http/` folder has ready-made
requests for IntelliJ's HTTP client or VS Code's REST Client.

- [Conventions](#conventions)
- [Accounts and tokens](#accounts-and-tokens) (identity-service)
- [Drivers](#drivers) (driver-service)
- [Trips](#trips) (trip-service)
- [Offers](#offers) (dispatch-service)
- [Live updates](#live-updates) (notification-service)
- [Admin](#admin)
- [Internal endpoints](#internal-endpoints)

## Conventions

- **JSON** in and out. Times are ISO 8601 in UTC (`2026-11-28T10:00:00.123Z`), ids are UUIDs, and coordinates
  are `{"lat": 12.9756, "lng": 77.6050}` in degrees (latitude within ±85.05, longitude within ±180).
- **Money** is `{"amount": 7800, "currency": "INR"}`, with the amount in minor units (paise), never a float.
- **Authentication:** `Authorization: Bearer <accessToken>` from `POST /api/auth/token`. Each endpoint below names
  the role it needs: `RIDER`, `DRIVER` or `ADMIN`. Without a valid token the answer is 401; with the wrong role,
  403.
- **Request ids:** send `X-Request-Id` (up to 64 letters, digits and `. _ : -`) or the gateway makes one.
  It comes back on the response, is in every log line the request causes, and is in every error body.
- **Fields that don't apply are left out**, for example `driver` on a trip that has none yet.
- **Rate limits** are token buckets per signed-in user (or per address when anonymous), separate for each group of
  routes:

  | Routes | Refill | Burst |
  |---|---|---|
  | `POST /api/auth/token` | 1 per second, per address | 5 |
  | `POST /api/drivers/me/location` | 5 per second | 10 |
  | everything else | 20 per second | 40 |

  Over the limit, the answer is 429 with no body and `X-RateLimit-Remaining: 0`. Wait and send it again.

### Errors

Every error is [Problem Details](https://www.rfc-editor.org/rfc/rfc9457) (`application/problem+json`) with two
extra fields: a stable `code` to branch on, and the `requestId`.

```json
{
  "type": "https://ridegrid.dev/problems/active-trip-exists",
  "title": "Conflict",
  "status": 409,
  "detail": "You already have a trip in progress",
  "instance": "/api/trips",
  "code": "ACTIVE_TRIP_EXISTS",
  "requestId": "3f2c8a1e-6d0b-4b8e-9a51-2c7d4e0f9b13"
}
```

A validation failure is 400 `VALIDATION_FAILED` with an `errors` list of `{field, message}`. These codes can
come from any endpoint:

| Status | Code | When |
|---|---|---|
| 400 | `VALIDATION_FAILED` | A field is missing or out of range |
| 401 | `UNAUTHORIZED` | No token |
| 401 | `INVALID_TOKEN` | The token is expired, forged, from another issuer, or has an unknown role |
| 403 | `FORBIDDEN` | The token's role may not call this endpoint |
| 404 | `NOT_FOUND` | No such path (including every `/internal/**` path) |
| 503 | `SERVICE_UNAVAILABLE` | The service behind the path isn't reachable right now |
| 504 | `GATEWAY_TIMEOUT` | The service didn't answer within 10 s |
| 500 | `INTERNAL_ERROR` | A bug. The detail is generic; quote the `requestId` |

## Accounts and tokens

| Endpoint | Role | Body | Answer |
|---|---|---|---|
| `POST /api/auth/register` | none | `{email, password, displayName, role}` | 201 `{userId}` |
| `POST /api/auth/token` | none | `{email, password}` | 200 `{accessToken, tokenType: "Bearer", expiresIn: 3600}` |
| `GET /api/users/me` | any | | 200 `{userId, email, displayName, role}` |
| `GET /.well-known/jwks.json` | none | | 200, the public key set for checking tokens (cached 5 minutes) |

- `role` on sign-up is `RIDER` or `DRIVER`. The admin account is created from configuration, never by sign-up.
- Passwords are 8 to 72 characters (BCrypt's limit is 72 bytes). Emails are stored lower-case.
- An unknown email and a wrong password get the same 401, so the answer doesn't reveal who has an account.

| Status | Code | When |
|---|---|---|
| 409 | `EMAIL_TAKEN` | Someone signed up with that email already |
| 400 | `ROLE_NOT_ALLOWED` | Sign-up asked for `ADMIN` |
| 400 | `PASSWORD_TOO_LONG` | Over 72 bytes once encoded as UTF-8 |
| 401 | `BAD_CREDENTIALS` | Unknown email or wrong password |
| 404 | `USER_NOT_FOUND` | `/api/users/me` for an account deleted after the token was issued |

## Drivers

All of these need the `DRIVER` role and act on the caller.

| Endpoint | Body | Answer |
|---|---|---|
| `PUT /api/drivers/me/profile` | `{vehicleMake, vehicleModel, vehicleColor, plateNumber}` | 200 `{driverId, displayName, vehicle: {make, model, color, plate}, updatedAt}` |
| `GET /api/drivers/me` | | 200 `{profile, state, offerId, tripId, lastSeenAt}` |
| `POST /api/drivers/me/online` | `{lat, lng}` | 200 `{state}` |
| `POST /api/drivers/me/location` | `{lat, lng}` | 202 |
| `POST /api/drivers/me/offline` | | 200 `{state}` |

- `state` is `OFFLINE`, `AVAILABLE`, `HELD` (an offer is waiting for this driver) or `ON_TRIP`.
- **Send a location every few seconds while online.** A driver silent for 60 s can't be offered trips and is taken
  off the map. The next location then answers 409 `NOT_ONLINE`, and the app should go online again.
- Going offline during a trip is allowed: the driver leaves the map, but the trip keeps them.
- Plates are stored upper case without spaces or dashes.

| Status | Code | When |
|---|---|---|
| 409 | `PLATE_TAKEN` | Another driver has that plate |
| 400 | `INVALID_PLATE` | Not 2-16 letters and digits once spaces and dashes are removed |
| 409 | `PROFILE_REQUIRED` | Going online before saving a car |
| 409 | `NOT_ONLINE` | A location from a driver who isn't online (any more) |

## Trips

| Endpoint | Role | Body | Answer |
|---|---|---|---|
| `POST /api/trips/quotes` | RIDER | `{pickup, dropoff}` | 200 Quote |
| `POST /api/trips` | RIDER | `{quoteId}`, plus the `Idempotency-Key` header | 201 Trip, or 200 with the same trip for a repeated key |
| `GET /api/trips/{tripId}` | the trip's rider or driver, or ADMIN | | 200 Trip |
| `GET /api/trips?page=0&size=20` | RIDER or DRIVER | | 200 Page of the caller's trips, newest first |
| `POST /api/trips/{tripId}/cancel` | the trip's rider or driver | `{reason}` (optional) | 200 Trip |
| `POST /api/trips/{tripId}/arrived` | the trip's driver | | 200 Trip |
| `POST /api/trips/{tripId}/start` | the trip's driver | | 200 Trip |
| `POST /api/trips/{tripId}/complete` | the trip's driver | | 200 Trip |

**Quote:** `{quoteId, fare, distanceMeters, durationSeconds, surgeMultiplier, pickup, dropoff, expiresAt}`. The
price is held for 2 minutes and for this rider only. The distance is the straight line times 1.3, the duration
an estimate at 25 km/h, and the fare a base plus per-km and per-minute parts, at least ₹60, rounded to the
rupee.

**Trip:**

```json
{
  "id": "0dd53f0c-6985-43cd-a264-42f220a5ebfa",
  "status": "DRIVER_ASSIGNED",
  "riderId": "6b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
  "driverId": "467f0260-1fde-4bc1-bc7c-38c09f11cd55",
  "driver": { "name": "Asha", "vehicle": "White Maruti Dzire · KA01AB1234" },
  "pickup": { "lat": 12.975, "lng": 77.61 },
  "dropoff": { "lat": 12.9352, "lng": 77.6245 },
  "fare": { "amount": 13500, "currency": "INR" },
  "surgeMultiplier": 1.00,
  "distanceMeters": 6060,
  "durationSeconds": 873,
  "requestedAt": "2026-11-28T11:05:18.402Z",
  "assignedAt": "2026-11-28T11:05:22.019Z"
}
```

`arrivedAt`, `startedAt` and `completedAt` appear as the trip gets there; a cancelled trip has `cancelledBy`
(`RIDER`, `DRIVER` or `SYSTEM`) and maybe a `cancelReason`. A page is `{items, page, size, totalItems}`.

**The lifecycle:** `REQUESTED` → `DRIVER_ASSIGNED` → `DRIVER_ARRIVED` → `IN_PROGRESS` → `COMPLETED`. A trip can also
end as `CANCELLED` (by the rider before it starts, or by its driver once assigned) or `UNFULFILLED` (no driver
found). The assignment comes from dispatch; the driver makes the other moves. See
[the state machine](architecture.md#state-machines).

**Idempotency:** `POST /api/trips` needs an `Idempotency-Key` header of 1-64 characters from `A-Z a-z 0-9 . _ : -`.
Use a new key for each trip the rider means to request, and the same key when retrying one. A repeat within 24
hours returns the original trip with 200.

| Status | Code | When |
|---|---|---|
| 422 | `QUOTE_EXPIRED` | The quote is over 2 minutes old, was used already, or belongs to someone else |
| 409 | `ACTIVE_TRIP_EXISTS` | The rider already has a trip that hasn't ended |
| 400 | `IDEMPOTENCY_KEY_REQUIRED` | The header is missing or malformed |
| 409 | `REQUEST_IN_PROGRESS` | The same key is still being processed; retry in a moment |
| 404 | `TRIP_NOT_FOUND` | No such trip, or the caller isn't part of it (the same answer, so ids can't be probed) |
| 403 | `NOT_YOUR_TRIP` | A driver acting on a trip assigned to someone else |
| 409 | `ILLEGAL_TRIP_TRANSITION` | The move isn't allowed from the trip's status, for example starting before arriving |
| 409 | `CONCURRENT_UPDATE` | Someone else changed the trip at the same moment; read it and try again |

## Offers

All of these need the `DRIVER` role, and the offer must be the caller's.

| Endpoint | Answer |
|---|---|
| `GET /api/dispatch/offers/current` | 200 Offer if one is waiting for this driver, else 404 `OFFER_NOT_FOUND` |
| `POST /api/dispatch/offers/{offerId}/accept` | 200 Offer with `status: ACCEPTED` |
| `POST /api/dispatch/offers/{offerId}/decline` | 204 |

**Offer:** `{offerId, tripId, status, pickup, dropoff, fare, distanceMeters, expiresAt}`, where `distanceMeters`
is from the driver to the pickup. An offer arrives on the driver's live stream as `offer.created`; the current-
offer endpoint lets an app that reconnected catch up. A driver has 15 s to answer; after that the offer
expires and the next driver is asked.

| Status | Code | When |
|---|---|---|
| 404 | `OFFER_NOT_FOUND` | No such offer, or it was made to another driver |
| 409 | `OFFER_CLOSED` | Already answered, expired, or cancelled because the rider cancelled |
| 503 | `DRIVER_SERVICE_UNAVAILABLE` | Accepting needs driver-service, which didn't answer. The offer stays open: try again |

## Live updates

`GET /api/notifications/stream` (any role) is a Server-Sent Events stream of everything that concerns the
caller. Browsers can't set headers on an `EventSource`, so this endpoint, and only this one, also accepts the
token as `?access_token=<token>`.

```bash
curl -N http://localhost:8000/api/notifications/stream -H "Authorization: Bearer $TOKEN"
```

The stream opens with a `:connected` comment and sends a `:ping` comment every 15 s to keep proxies from closing
it. Each event's `id` is the id of the Kafka event behind it.

| Event | Sent to | Data |
|---|---|---|
| `trip.updated` | the trip's rider, and its driver once there is one | `{event, tripId, status, riderId, driverId, driver, pickup, dropoff, fare, surgeMultiplier, cancelledBy, cancelReason}`, where `event` is the trip event's type, such as `trip.driver-assigned` |
| `offer.created` | the offered driver | `{offerId, tripId, pickup, dropoff, fare, distanceMeters, expiresAt}` |
| `offer.closed` | the offered driver | `{offerId, tripId, reason}`, reason `EXPIRED`, `HOLD_LOST` or `TRIP_CANCELLED` |

```
id:5b1e0f7a-2c44-4d3b-8a6e-91f0c2d7e8a4
event:offer.created
data:{"offerId":"…","tripId":"…","pickup":{"lat":12.975,"lng":77.61},"dropoff":{"lat":12.9352,"lng":77.6245},"fare":{"amount":13500,"currency":"INR"},"distanceMeters":740,"expiresAt":"2026-11-28T11:05:34.811Z"}
```

Streams aren't replayed: an app that reconnects reads the current state with `GET /api/trips/{tripId}` or
`GET /api/dispatch/offers/current`.

## Admin

| Endpoint | Role | Answer |
|---|---|---|
| `GET /api/admin/drivers` | ADMIN | 200 `[{driverId, name, lat, lng, state, tripId, lastSeenAt}]`, every online driver |
| `GET /api/admin/trips?status=IN_PROGRESS&page=0&size=20` | ADMIN | 200 Page of trips; without `status`, every active trip |

## Internal endpoints

dispatch-service calls these on driver-service. They need the header `X-Internal-Token`, and the gateway never
routes them (from outside, any `/internal/**` path is 404). Listed here so the whole surface is in one place.

| Endpoint | Answer |
|---|---|
| `GET /internal/drivers/nearby?lat=&lng=&radiusKm=&limit=` | `[{driverId, lat, lng, distanceMeters}]`, available and recently seen drivers, nearest first |
| `GET /internal/drivers/{driverId}` | `{driverId, displayName, vehicle: {make, model, color, plate, summary}}`, or 404 `DRIVER_NOT_FOUND` |
| `POST /internal/drivers/{driverId}/holds` with `{offerId, tripId, ttlSeconds}` | 200 `{held: true}`, or 409 `{held: false, reason}` with reason `NOT_AVAILABLE`, `OFFLINE` or `STALE` |
| `DELETE /internal/drivers/{driverId}/holds/{offerId}` | 204, also when there was nothing to release |
| `POST /internal/drivers/{driverId}/holds/{offerId}/confirm` with `{tripId}` | 200, or 409 `HOLD_LOST`. Confirming the same hold twice is fine |
