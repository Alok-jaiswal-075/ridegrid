-- release: give a held driver back, because the offer was declined, expired or cancelled.
-- KEYS: 1 geo:available, 2 geo:online, 3 state, 4 holds
-- ARGV: 1 driverId, 2 offerId
-- Returns 1 released, 0 not held by this offer (already released, confirmed, or held for another one).
-- Compare-and-set on the offer id: a late release can never free a driver held for a newer offer.
local id, offer = ARGV[1], ARGV[2]
local state = redis.call('HGET', KEYS[3], id)
local prefix = 'HELD:' .. offer .. ':'
if not state or string.sub(state, 1, #prefix) ~= prefix then
  return 0
end

redis.call('HSET', KEYS[3], id, 'AVAILABLE')
redis.call('ZREM', KEYS[4], id)
local position = redis.call('GEOPOS', KEYS[2], id)[1]
if position then
  redis.call('GEOADD', KEYS[1], position[1], position[2], id)
end
return 1
