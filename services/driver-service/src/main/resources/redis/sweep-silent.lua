-- sweep-silent: the janitor. Takes drivers whose app stopped pinging off the map.
-- KEYS: 1 geo:available, 2 geo:online, 3 seen, 4 state, 5 holds
-- ARGV: 1 staleAfterMs, 2 batch
-- Returns the ids swept. AVAILABLE becomes OFFLINE, HELD loses its hold and becomes OFFLINE (the offer can no
-- longer be confirmed), ON_TRIP keeps its trip: the trip still owns the driver until it ends.
local function now_ms()
  local t = redis.call('TIME')
  return tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
end

local cutoff = now_ms() - tonumber(ARGV[1])
local ids = redis.call('ZRANGEBYSCORE', KEYS[3], '-inf', '(' .. string.format('%d', cutoff),
  'LIMIT', 0, tonumber(ARGV[2]))

for _, id in ipairs(ids) do
  redis.call('ZREM', KEYS[1], id)
  redis.call('ZREM', KEYS[2], id)
  redis.call('ZREM', KEYS[3], id)
  local state = redis.call('HGET', KEYS[4], id)
  if state == 'AVAILABLE' then
    redis.call('HDEL', KEYS[4], id)
  elseif state and string.sub(state, 1, 5) == 'HELD:' then
    redis.call('HDEL', KEYS[4], id)
    redis.call('ZREM', KEYS[5], id)
  end
end
return ids
