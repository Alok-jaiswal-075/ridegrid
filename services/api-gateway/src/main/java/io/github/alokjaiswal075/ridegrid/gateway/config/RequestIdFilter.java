package io.github.alokjaiswal075.ridegrid.gateway.config;

import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Gives every request an {@code X-Request-Id} before anything else runs: the client's own if it's well formed,
 * otherwise a new UUID. The id is forwarded to the service (whose logs and errors carry it) and returned on the
 * response, including the gateway's own 401, 404 and 429 answers.
 */
public class RequestIdFilter implements WebFilter, Ordered {

    public static final String HEADER = "X-Request-Id";

    /**
     * Also kept as an exchange attribute: error handlers receive the exchange as it was before this filter replaced
     * the request, but the attributes are shared.
     */
    public static final String ATTRIBUTE = RequestIdFilter.class.getName() + ".requestId";

    /** First of all filters, so even a refused request is traceable. */
    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE;

    /** The same rule the services apply, so an id is never rewritten on the way in. */
    private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String incoming = exchange.getRequest().getHeaders().getFirst(HEADER);
        String requestId = incoming != null && ACCEPTED.matcher(incoming).matches()
                ? incoming
                : UUID.randomUUID().toString();
        exchange.getAttributes().put(ATTRIBUTE, requestId);
        ServerHttpRequest request = exchange.getRequest().mutate()
                .headers(headers -> headers.set(HEADER, requestId))
                .build();
        // Set when the response is committed, so it replaces the copy the service sends back instead of doubling it
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(HEADER, requestId);
            return Mono.empty();
        });
        return chain.filter(exchange.mutate().request(request).build());
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
