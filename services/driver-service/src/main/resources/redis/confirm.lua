-- confirm: the driver accepted, so the hold becomes the trip.
-- KEYS: 1 state, 2 holds
-- ARGV: 1 driverId, 2 offerId, 3 tripId
-- Returns 1 confirmed (or already confirmed for this trip), 0 mismatch: the hold is gone (expired and released, the
-- driver went offline, or the trip ended first) or belongs to another offer. Dispatch then treats the offer as lost.
-- Idempotent for a retried accept: if the first confirm worked but its answer was lost, the retry finds the driver
-- ON_TRIP for this trip and gets 1 again. Only one offer per trip can ever reach confirm, so that is safe.
local id, offer, trip = ARGV[1], ARGV[2], ARGV[3]
local state = redis.call('HGET', KEYS[1], id)
if state == 'ON_TRIP:' .. trip then
  return 1
end
if state ~= 'HELD:' .. offer .. ':' .. trip then
  return 0
end
redis.call('HSET', KEYS[1], id, 'ON_TRIP:' .. trip)
redis.call('ZREM', KEYS[2], id)
return 1
