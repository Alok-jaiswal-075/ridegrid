package io.github.alokjaiswal075.ridegrid.trip.infra;

import io.github.alokjaiswal075.ridegrid.trip.domain.Quote;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Quotes live in Redis under {@code rg:quote:<quoteId>} for their time to live, then simply vanish. There's nothing
 * to clean up, and an expired quote can't be used because it isn't there.
 */
@Component
public class QuoteStore {

    private static final String PREFIX = "rg:quote:";

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    public QuoteStore(StringRedisTemplate redis, JsonMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void save(Quote quote, Duration ttl) {
        redis.opsForValue().set(key(quote.quoteId()), json.writeValueAsString(quote), ttl);
    }

    public Optional<Quote> find(UUID quoteId) {
        return Optional.ofNullable(redis.opsForValue().get(key(quoteId)))
                .map(value -> json.readValue(value, Quote.class));
    }

    /** A quote buys one trip. */
    public void delete(UUID quoteId) {
        redis.delete(key(quoteId));
    }

    static String key(UUID quoteId) {
        return PREFIX + quoteId;
    }
}
