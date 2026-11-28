#!/usr/bin/env bash
# End-to-end happy path through the gateway, against a running stack (`make up`, then `make smoke`).
#
# A rider and a driver sign up. The driver saves a car, goes online and keeps pinging. Both open their live update
# streams. The rider gets a quote and requests a trip; the offer reaches the driver's stream; the driver accepts,
# arrives, starts and completes. The script then checks the final states, what each stream received, and that the
# driver is free again. It exits non-zero at the first thing that isn't as expected.
set -euo pipefail

BASE_URL="${BASE_URL:-http://localhost:${GATEWAY_PORT:-8000}}"
WAIT_SECONDS="${WAIT_SECONDS:-20}"

for tool in curl jq; do
  command -v "$tool" >/dev/null || { echo "smoke: $tool is required" >&2; exit 1; }
done

work="$(mktemp -d)"
background=()
cleanup() {
  for pid in "${background[@]}"; do kill "$pid" 2>/dev/null || true; done
  rm -rf "$work"
}
trap cleanup EXIT

step() { printf '  %-52s' "$1"; }
ok() { printf 'ok%s\n' "${1:+  ($1)}"; }
fail() { printf 'FAILED\n\nsmoke: %s\n' "$1" >&2; exit 1; }
now_ms() { date +%s%3N; }

# api METHOD PATH EXPECTED_STATUS [TOKEN] [BODY] [EXTRA_HEADER]: prints the response body
api() {
  local method=$1 path=$2 expected=$3 token=${4:-} body=${5:-} extra=${6:-}
  local args=(-s -o "$work/body" -w '%{http_code}' --max-time 15 -X "$method" "$BASE_URL$path")
  [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token")
  [[ -n "$body" ]] && args+=(-H 'Content-Type: application/json' -d "$body")
  [[ -n "$extra" ]] && args+=(-H "$extra")
  local status
  status=$(curl "${args[@]}") || fail "$method $path did not answer"
  [[ "$status" == "$expected" ]] || fail "$method $path returned $status, expected $expected: $(cat "$work/body")"
  cat "$work/body"
}

# wait_for DESCRIPTION COMMAND...: retries the command every 0.5 s until it succeeds or WAIT_SECONDS pass
wait_for() {
  local what=$1; shift
  local deadline=$(( $(date +%s) + WAIT_SECONDS ))
  until "$@"; do
    (( $(date +%s) < deadline )) || fail "timed out after ${WAIT_SECONDS}s waiting for $what"
    sleep 0.5
  done
}

# A pickup point unlikely to have another driver standing on it, with the smoke driver about 50 m away
run="$(date +%s%N)"
lat_offset=$(( 10#${run: -4} % 400 ))
pickup_lat="12.9$(printf '%03d' $(( 300 + lat_offset )))"
pickup_lng="77.6100"
driver_lat="$pickup_lat"
driver_lng="77.6105"

echo "RideGrid smoke test against $BASE_URL"

# The gateway's actuator is on its unpublished management port, so check it through a public route instead:
# the signing keys need no token and come from identity-service
step "gateway is up and routing"
curl -sf --max-time 5 "$BASE_URL/.well-known/jwks.json" | jq -e '.keys | length > 0' >/dev/null \
  || fail "the gateway did not return the signing keys from identity-service"
ok

step "rider and driver sign up and log in"
password="smoke-password-$run"
api POST /api/auth/register 201 "" "{\"email\":\"rider-$run@smoke.test\",\"password\":\"$password\",\"displayName\":\"Smoke Rider\",\"role\":\"RIDER\"}" >/dev/null
api POST /api/auth/register 201 "" "{\"email\":\"driver-$run@smoke.test\",\"password\":\"$password\",\"displayName\":\"Smoke Driver\",\"role\":\"DRIVER\"}" >/dev/null
rider_token=$(api POST /api/auth/token 200 "" "{\"email\":\"rider-$run@smoke.test\",\"password\":\"$password\"}" | jq -r .accessToken)
driver_token=$(api POST /api/auth/token 200 "" "{\"email\":\"driver-$run@smoke.test\",\"password\":\"$password\"}" | jq -r .accessToken)
ok

step "driver saves a car and goes online"
api PUT /api/drivers/me/profile 200 "$driver_token" \
  "{\"vehicleMake\":\"Maruti\",\"vehicleModel\":\"Dzire\",\"vehicleColor\":\"White\",\"plateNumber\":\"SM${run: -8}\"}" >/dev/null
state=$(api POST /api/drivers/me/online 200 "$driver_token" "{\"lat\":$driver_lat,\"lng\":$driver_lng}" | jq -r .state)
[[ "$state" == AVAILABLE ]] || fail "driver is $state after going online"
# Keep pinging every 3 s, as the app would, so the driver stays fresh for the whole run
( while true; do
    curl -s -o /dev/null --max-time 5 -X POST "$BASE_URL/api/drivers/me/location" -H "Authorization: Bearer $driver_token" \
      -H 'Content-Type: application/json' -d "{\"lat\":$driver_lat,\"lng\":$driver_lng}"
    sleep 3
  done ) &
background+=($!)
ok

step "both open their live update streams"
curl -s -N "$BASE_URL/api/notifications/stream" -H "Authorization: Bearer $rider_token" >"$work/rider.sse" &
background+=($!)
# The driver uses the query parameter, as a browser EventSource would
curl -s -N "$BASE_URL/api/notifications/stream?access_token=$driver_token" >"$work/driver.sse" &
background+=($!)
wait_for "the rider stream" grep -q '^:connected' "$work/rider.sse"
wait_for "the driver stream" grep -q '^:connected' "$work/driver.sse"
ok

step "rider gets a quote"
quote=$(api POST /api/trips/quotes 200 "$rider_token" \
  "{\"pickup\":{\"lat\":$pickup_lat,\"lng\":$pickup_lng},\"dropoff\":{\"lat\":12.9352,\"lng\":77.6245}}")
quote_id=$(jq -r .quoteId <<<"$quote")
ok "$(jq -r '"\(.fare.amount / 100) \(.fare.currency), \(.distanceMeters) m"' <<<"$quote")"

step "rider requests the trip"
requested_at=$(now_ms)
trip=$(api POST /api/trips 201 "$rider_token" "{\"quoteId\":\"$quote_id\"}" "Idempotency-Key: smoke-$run")
trip_id=$(jq -r .id <<<"$trip")
[[ "$(jq -r .status <<<"$trip")" == REQUESTED ]] || fail "new trip is not REQUESTED"
ok

step "the same request again returns the same trip"
again=$(api POST /api/trips 200 "$rider_token" "{\"quoteId\":\"$quote_id\"}" "Idempotency-Key: smoke-$run")
[[ "$(jq -r .id <<<"$again")" == "$trip_id" ]] || fail "a repeated Idempotency-Key created another trip"
ok

step "the offer reaches the driver's stream"
offer_arrived() { grep -q '^event:offer.created' "$work/driver.sse"; }
wait_for "offer.created on the driver stream" offer_arrived
offered_at=$(now_ms)
offer=$(grep -A1 '^event:offer.created' "$work/driver.sse" | grep '^data:' | head -1 | sed 's/^data://')
offer_id=$(jq -r .offerId <<<"$offer")
[[ "$(jq -r .tripId <<<"$offer")" == "$trip_id" ]] || fail "the offer is for another trip"
ok "$(( offered_at - requested_at )) ms after the request"

step "driver accepts"
accepted=$(api POST "/api/dispatch/offers/$offer_id/accept" 200 "$driver_token" | jq -r .status)
[[ "$accepted" == ACCEPTED ]] || fail "offer is $accepted after accepting"
trip_assigned() { [[ "$(api GET "/api/trips/$trip_id" 200 "$rider_token" | jq -r .status)" == DRIVER_ASSIGNED ]]; }
wait_for "the trip to be assigned" trip_assigned
assigned_at=$(now_ms)
ok "assigned $(( assigned_at - requested_at )) ms after the request"

step "rider sees the driver and the car"
assigned=$(api GET "/api/trips/$trip_id" 200 "$rider_token")
[[ "$(jq -r .driver.name <<<"$assigned")" == "Smoke Driver" ]] || fail "trip shows driver $(jq -c .driver <<<"$assigned")"
ok "$(jq -r .driver.vehicle <<<"$assigned")"

step "driver arrives, starts and completes"
for move in arrived start complete; do
  api POST "/api/trips/$trip_id/$move" 200 "$driver_token" >/dev/null
done
final=$(api GET "/api/trips/$trip_id" 200 "$rider_token" | jq -r .status)
[[ "$final" == COMPLETED ]] || fail "trip ended as $final"
ok

step "driver is available again"
driver_free() { [[ "$(api GET /api/drivers/me 200 "$driver_token" | jq -r .state)" == AVAILABLE ]]; }
wait_for "the driver to be freed" driver_free
ok

step "the rider's stream told the whole story"
rider_saw_all() {
  local seen
  seen=$(grep '^data:' "$work/rider.sse" | sed 's/^data://' | jq -r .status | tr '\n' ' ')
  [[ "$seen" == "REQUESTED DRIVER_ASSIGNED DRIVER_ARRIVED IN_PROGRESS COMPLETED " ]]
}
wait_for "all five statuses on the rider stream" rider_saw_all
ok

step "the driver's stream had the offer and the ride"
driver_saw_ride() { [[ "$(grep -c '^event:trip.updated' "$work/driver.sse")" -ge 4 ]]; }
wait_for "four trip updates on the driver stream" driver_saw_ride
ok

api POST /api/drivers/me/offline 200 "$driver_token" >/dev/null

echo
echo "Smoke test passed: trip $trip_id, offer after $(( offered_at - requested_at )) ms," \
  "assigned after $(( assigned_at - requested_at )) ms."
