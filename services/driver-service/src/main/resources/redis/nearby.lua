-- nearby: the closest available drivers who have pinged recently, nearest first.
-- KEYS: 1 geo:available, 2 seen
-- ARGV: 1 lng, 2 lat, 3 radius in meters, 4 limit, 5 staleAfterMs
-- Returns up to `limit` entries of {driverId, distance in meters, lng, lat}.
-- The index only ever holds AVAILABLE drivers, so the only filter left is freshness. It asks GEOSEARCH for a few
-- more than `limit`, so that silent drivers not yet swept don't leave the answer short.
local function now_ms()
  local t = redis.call('TIME')
  return tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local limit = tonumber(ARGV[4])
local cutoff = now_ms() - tonumber(ARGV[5])
local found = redis.call('GEOSEARCH', KEYS[1], 'FROMLONLAT', ARGV[1], ARGV[2],
  'BYRADIUS', ARGV[3], 'm', 'ASC', 'COUNT', limit * 3, 'WITHCOORD', 'WITHDIST')

local result = {}
for _, entry in ipairs(found) do
  local id = entry[1]
  local seen = redis.call('ZSCORE', KEYS[2], id)
  if seen and tonumber(seen) >= cutoff then
    table.insert(result, {id, entry[2], entry[3][1], entry[3][2]})
    if #result >= limit then
      break
    end
  end
end
return result
