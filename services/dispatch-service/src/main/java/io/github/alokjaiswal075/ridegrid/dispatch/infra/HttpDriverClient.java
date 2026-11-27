package io.github.alokjaiswal075.ridegrid.dispatch.infra;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverServiceException;
import io.github.alokjaiswal075.ridegrid.dispatch.config.DriverClientProperties;
import io.github.alokjaiswal075.ridegrid.web.request.RequestIdPropagation;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * driver-service's internal API over HTTP, with the shared X-Internal-Token and the caller's request id.
 *
 * <p>Timeouts keep a matching round from hanging on a slow driver-service: 1 s to connect, 2 s to answer. Reads
 * (nearby, details) are retried once, because repeating them is harmless. Commands are not retried here: a hold
 * that timed out may still have happened, and the hold's deadline frees the driver if nobody follows up on it.
 */
public class HttpDriverClient implements DriverClient {

    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    private final RestClient http;

    record NearbyResponse(UUID driverId, double lat, double lng, int distanceMeters) {
    }

    record HoldResponse(boolean held, String reason) {
    }

    record DetailsResponse(UUID driverId, String displayName, Vehicle vehicle) {
        record Vehicle(String summary) {
        }
    }

    /**
     * @param builder Spring Boot's builder, which records a client span for every call and puts the trace context in
     *                the request headers, so a trace continues into driver-service
     */
    public HttpDriverClient(RestClient.Builder builder, DriverClientProperties properties, String internalToken) {
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(client);
        requests.setReadTimeout(properties.readTimeout());
        this.http = builder
                .baseUrl(properties.url())
                .requestFactory(requests)
                .defaultHeader(INTERNAL_TOKEN_HEADER, internalToken == null ? "" : internalToken)
                .requestInterceptor(RequestIdPropagation.interceptor())
                .build();
    }

    @Override
    public List<Candidate> nearby(GeoPoint pickup, double radiusKm, int limit) {
        NearbyResponse[] found = retryOnce(() -> call("search nearby drivers", () -> http.get()
                .uri(uri -> uri.path("/internal/drivers/nearby")
                        .queryParam("lat", pickup.lat())
                        .queryParam("lng", pickup.lng())
                        .queryParam("radiusKm", radiusKm)
                        .queryParam("limit", limit)
                        .build())
                .retrieve()
                .body(NearbyResponse[].class)));
        if (found == null) {
            return List.of();
        }
        return List.of(found).stream()
                .map(n -> new Candidate(n.driverId(), new GeoPoint(n.lat(), n.lng()), n.distanceMeters()))
                .toList();
    }

    @Override
    public HoldOutcome hold(UUID driverId, UUID offerId, UUID tripId, Duration ttl) {
        return call("hold driver " + driverId, () -> http.post()
                .uri("/internal/drivers/{id}/holds", driverId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("offerId", offerId, "tripId", tripId, "ttlSeconds", ttl.toSeconds()))
                .exchange((request, response) -> {
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return HoldOutcome.HELD;
                    }
                    if (response.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                        HoldResponse refused = response.bodyTo(HoldResponse.class);
                        return refused == null || refused.reason() == null
                                ? HoldOutcome.NOT_AVAILABLE
                                : HoldOutcome.valueOf(refused.reason());
                    }
                    throw new DriverServiceException("Hold failed with " + response.getStatusCode());
                }));
    }

    @Override
    public void release(UUID driverId, UUID offerId) {
        call("release driver " + driverId, () -> http.delete()
                .uri("/internal/drivers/{id}/holds/{offerId}", driverId, offerId)
                .retrieve()
                .toBodilessEntity());
    }

    @Override
    public boolean confirm(UUID driverId, UUID offerId, UUID tripId) {
        return call("confirm driver " + driverId, () -> http.post()
                .uri("/internal/drivers/{id}/holds/{offerId}/confirm", driverId, offerId)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("tripId", tripId))
                .exchange((request, response) -> {
                    if (response.getStatusCode().is2xxSuccessful()) {
                        return true;
                    }
                    if (response.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                        return false;
                    }
                    throw new DriverServiceException("Confirm failed with " + response.getStatusCode());
                }));
    }

    @Override
    public DriverDetails details(UUID driverId) {
        DetailsResponse details = retryOnce(() -> call("read driver " + driverId, () -> http.get()
                .uri("/internal/drivers/{id}", driverId)
                .retrieve()
                .body(DetailsResponse.class)));
        if (details == null) {
            throw new DriverServiceException("No details for driver " + driverId);
        }
        String vehicle = details.vehicle() == null || details.vehicle().summary() == null
                ? ""
                : details.vehicle().summary();
        return new DriverDetails(details.driverId(), details.displayName(), vehicle);
    }

    /** Turns any client failure (timeout, refused connection, 4xx or 5xx) into one exception dispatch handles. */
    private static <T> T call(String what, Supplier<T> request) {
        try {
            return request.get();
        } catch (DriverServiceException e) {
            throw e;
        } catch (RestClientException e) {
            throw new DriverServiceException("driver-service could not " + what + ": " + e.getMessage(), e);
        }
    }

    private static <T> T retryOnce(Supplier<T> read) {
        try {
            return read.get();
        } catch (DriverServiceException first) {
            return read.get();
        }
    }
}
