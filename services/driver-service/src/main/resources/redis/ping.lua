-- ping: a location update from an online driver's app, every few seconds.
-- KEYS: 1 geo:available, 2 geo:online, 3 seen, 4 state
-- ARGV: 1 driverId, 2 lng, 3 lat
-- Returns 1 when recorded, -1 when the driver is offline (for example swept after going silent) and must go
-- online again. Only an AVAILABLE driver's position goes into the search index.
local function now_ms()
  local t = redis.call('TIME')
  return tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local id, lng, lat = ARGV[1], ARGV[2], ARGV[3]
local state = redis.call('HGET', KEYS[4], id)
if not state then
  return -1
end

redis.call('GEOADD', KEYS[2], lng, lat, id)
redis.call('ZADD', KEYS[3], string.format('%d', now_ms()), id)
if state == 'AVAILABLE' then
  redis.call('GEOADD', KEYS[1], lng, lat, id)
end
return 1
