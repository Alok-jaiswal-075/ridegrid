-- offline: a driver ends their shift.
-- KEYS: 1 geo:available, 2 geo:online, 3 seen, 4 state, 5 holds
-- ARGV: 1 driverId
-- Always returns 1. The driver leaves the map and the search index. AVAILABLE or HELD becomes OFFLINE (a held
-- offer can then no longer be confirmed). ON_TRIP stays: the trip still owns the driver until it ends.
local id = ARGV[1]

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
return 1
