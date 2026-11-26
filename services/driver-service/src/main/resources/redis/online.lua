-- online: a driver starts their shift (or re-sends it) at a position.
-- KEYS: 1 geo:available, 2 geo:online, 3 seen, 4 state
-- ARGV: 1 driverId, 2 lng, 3 lat
-- Returns 1 if the driver was offline and is now AVAILABLE, 0 if already online (only the position is updated).
-- A driver who is HELD or ON_TRIP keeps that state and stays out of the search index.
local function now_ms()
  local t = redis.call('TIME')
  return tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local id, lng, lat = ARGV[1], ARGV[2], ARGV[3]
local state = redis.call('HGET', KEYS[4], id)

redis.call('GEOADD', KEYS[2], lng, lat, id)
redis.call('ZADD', KEYS[3], string.format('%d', now_ms()), id)

if not state then
  redis.call('HSET', KEYS[4], id, 'AVAILABLE')
  redis.call('GEOADD', KEYS[1], lng, lat, id)
  return 1
end
if state == 'AVAILABLE' then
  redis.call('GEOADD', KEYS[1], lng, lat, id)
end
return 0
