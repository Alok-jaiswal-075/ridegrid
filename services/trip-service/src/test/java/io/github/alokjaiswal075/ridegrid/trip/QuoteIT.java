package io.github.alokjaiswal075.ridegrid.trip;

import io.github.alokjaiswal075.ridegrid.trip.app.Quotes;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class QuoteIT extends TripIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    Quotes quotes;

    @Autowired
    StringRedisTemplate redis;

    @Test
    void aRiderGetsAPriceHeldForTwoMinutes() throws Exception {
        UUID rider = UUID.randomUUID();

        String body = quote(TestJwts.rider(rider), 12.9716, 77.5946, 12.9352, 77.6245)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fare.currency").value("INR"))
                .andExpect(jsonPath("$.surgeMultiplier").value(1.0))
                .andExpect(jsonPath("$.pickup.lat").value(12.9716))
                .andReturn().getResponse().getContentAsString();

        JsonNode quote = JsonMapper.shared().readTree(body);
        UUID quoteId = UUID.fromString(quote.get("quoteId").asString());
        assertThat(quote.get("fare").get("amount").asLong() % 100).as("a whole rupee").isZero();
        assertThat(quote.get("distanceMeters").asInt()).isBetween(6_000, 7_000);
        assertThat(Instant.parse(quote.get("expiresAt").asString()))
                .isBetween(Instant.now().plusSeconds(110), Instant.now().plusSeconds(121));
        assertThat(redis.getExpire("rg:quote:" + quoteId)).isBetween(100L, 120L);
        assertThat(quotes.find(rider, quoteId)).isPresent();
        assertThat(quotes.find(UUID.randomUUID(), quoteId)).as("bound to the rider who asked").isEmpty();
    }

    @Test
    void onlyRidersAskForQuotes() throws Exception {
        quote(TestJwts.driver(UUID.randomUUID()), 12.97, 77.59, 12.93, 77.62)
                .andExpect(status().isForbidden());
    }

    @Test
    void aPlaceOffTheMapIsRefusedByField() throws Exception {
        quote(TestJwts.rider(UUID.randomUUID()), 91.0, 77.59, 12.93, 77.62)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("pickup.lat"));
    }

    private ResultActions quote(RequestPostProcessor caller, double fromLat, double fromLng, double toLat,
                                double toLng) throws Exception {
        return mvc.perform(post("/api/trips/quotes")
                .with(caller)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"pickup": {"lat": %s, "lng": %s}, "dropoff": {"lat": %s, "lng": %s}}
                        """.formatted(fromLat, fromLng, toLat, toLng)));
    }
}
