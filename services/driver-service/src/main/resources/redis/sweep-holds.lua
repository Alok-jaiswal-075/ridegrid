-- sweep-holds: the safety net for holds nobody ended. Normally dispatch releases or confirms a hold well before
-- its deadline; this frees the driver if dispatch crashed between holding the driver and recording the offer.
-- KEYS: 1 geo:available, 2 geo:online, 3 state, 4 holds
-- ARGV: 1 batch
-- Returns the ids whose deadline passed. A driver still HELD becomes AVAILABLE again.
local function now_ms()
  local t = redis.call('TIME')
  return tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local ids = redis.call('ZRANGEBYSCORE', KEYS[4], '-inf', string.format('%d', now_ms()),
  'LIMIT', 0, tonumber(ARGV[1]))

for _, id in ipairs(ids) do
  redis.call('ZREM', KEYS[4], id)
  local state = redis.call('HGET', KEYS[3], id)
  if state and string.sub(state, 1, 5) == 'HELD:' then
    redis.call('HSET', KEYS[3], id, 'AVAILABLE')
    local position = redis.call('GEOPOS', KEYS[2], id)[1]
    if position then
      redis.call('GEOADD', KEYS[1], position[1], position[2], id)
    end
  end
end
return ids
