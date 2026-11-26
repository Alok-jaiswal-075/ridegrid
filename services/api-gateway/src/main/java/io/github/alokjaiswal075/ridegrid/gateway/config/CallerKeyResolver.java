package io.github.alokjaiswal075.ridegrid.gateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

/**
 * Names the rate-limit bucket for a request: {@code <route>:user:<sub>} for a signed-in caller, and
 * {@code <route>:ip:<address>} otherwise (sign-up and login). Including the route keeps each route's limit separate,
 * so pinging your location never uses up your budget for booking a trip.
 *
 * <p>The address is the TCP peer. There's no proxy in front of the gateway, so {@code X-Forwarded-For} would only be
 * a value the client chose, and isn't trusted.
 */
public class CallerKeyResolver implements KeyResolver {

    @Override
    public Mono<String> resolve(ServerWebExchange exchange) {
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        String routeId = route == null ? "unrouted" : route.getId();
        return exchange.getPrincipal()
                .map(principal -> "user:" + principal.getName())
                .switchIfEmpty(Mono.fromSupplier(() -> "ip:" + clientAddress(exchange)))
                .map(caller -> routeId + ":" + caller);
    }

    private static String clientAddress(ServerWebExchange exchange) {
        InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
        return remote == null || remote.getAddress() == null ? "unknown" : remote.getAddress().getHostAddress();
    }
}
