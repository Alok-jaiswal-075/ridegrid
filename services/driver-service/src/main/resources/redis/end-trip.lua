-- end-trip: a trip the driver was held for or driving has ended (completed, cancelled or unfulfilled).
-- KEYS: 1 geo:available, 2 geo:online, 3 seen, 4 state, 5 holds
-- ARGV: 1 driverId, 2 tripId, 3 staleAfterMs
-- Returns 1 freed, 0 not on that trip (already freed, or on another trip by now).
-- Matches both ON_TRIP:<trip> and HELD:*:<trip>, so it works whether the end arrives before or after the confirm.
-- The driver becomes AVAILABLE again only if still online and pinging; otherwise OFFLINE.
local function now_ms()
  local t = redis.call('TIME')
  return tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local id, trip = ARGV[1], ARGV[2]
local state = redis.call('HGET', KEYS[4], id)
if not state then
  return 0
end
local suffix = ':' .. trip
local held_for_trip = string.sub(state, 1, 5) == 'HELD:' and string.sub(state, -#suffix) == suffix
if state ~= 'ON_TRIP' .. suffix and not held_for_trip then
  return 0
end

redis.call('ZREM', KEYS[5], id)
local seen = redis.call('ZSCORE', KEYS[3], id)
local position = redis.call('GEOPOS', KEYS[2], id)[1]
if seen and now_ms() - tonumber(seen) <= tonumber(ARGV[3]) and position then
  redis.call('HSET', KEYS[4], id, 'AVAILABLE')
  redis.call('GEOADD', KEYS[1], position[1], position[2], id)
else
  redis.call('HDEL', KEYS[4], id)
  redis.call('ZREM', KEYS[1], id)
  redis.call('ZREM', KEYS[2], id)
  redis.call('ZREM', KEYS[3], id)
end
return 1
