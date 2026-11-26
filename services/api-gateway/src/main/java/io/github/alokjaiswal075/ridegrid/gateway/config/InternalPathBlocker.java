package io.github.alokjaiswal075.ridegrid.gateway.config;

import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.Locale;

/**
 * Answers 404 for anything under {@code /internal}, before security or routing see it.
 *
 * <p>No route points there today, so it would be a 404 anyway; this makes it a rule rather than an accident, so a
 * broad route added later can't expose the service-to-service API. 404 rather than 403, so the gateway doesn't even
 * confirm the paths exist. The check ignores case and repeated slashes.
 */
public class InternalPathBlocker implements WebFilter, Ordered {

    /** Runs before Spring Security's filter chain (order -100). */
    public static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 10;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String path = exchange.getRequest().getPath().value().replaceAll("/{2,}", "/").toLowerCase(Locale.ROOT);
        if (path.equals("/internal") || path.startsWith("/internal/")) {
            return GatewayProblems.write(exchange, HttpStatus.NOT_FOUND, "NOT_FOUND", "No such resource.");
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return ORDER;
    }
}
