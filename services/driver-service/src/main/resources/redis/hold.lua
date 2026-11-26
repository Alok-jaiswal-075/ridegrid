-- hold: reserve an available driver for one offer, so no other dispatcher can offer them a trip meanwhile.
-- KEYS: 1 geo:available, 2 seen, 3 state, 4 holds
-- ARGV: 1 driverId, 2 offerId, 3 tripId, 4 ttlMs, 5 staleAfterMs
-- Returns 1 held, 0 not available (held or on a trip already), -1 offline, -2 stale (silent for too long).
-- Check and change are one atomic step: of two dispatchers racing for one driver, exactly one gets 1.
local function now_ms()
  local t = redis.call('TIME')
  return tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local id, offer, trip = ARGV[1], ARGV[2], ARGV[3]
local state = redis.call('HGET', KEYS[3], id)
if not state then
  return -1
end
if state ~= 'AVAILABLE' then
  return 0
end

-- The bouncer: a driver whose app stopped pinging is never matched, even before the sweep notices
local now = now_ms()
local seen = redis.call('ZSCORE', KEYS[2], id)
if not seen or now - tonumber(seen) > tonumber(ARGV[5]) then
  return -2
end

redis.call('HSET', KEYS[3], id, 'HELD:' .. offer .. ':' .. trip)
redis.call('ZREM', KEYS[1], id)
-- The deadline is the safety net if dispatch never answers: sweep-holds frees the driver after it
redis.call('ZADD', KEYS[4], string.format('%d', now + tonumber(ARGV[4])), id)
return 1
