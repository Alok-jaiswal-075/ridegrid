package io.github.alokjaiswal075.ridegrid.gateway.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.net.UnknownHostException;

/**
 * The gateway's own failures in the problem format, instead of Spring's default error JSON:
 *
 * <ul>
 *   <li>A service that can't be reached (connection refused, or its name doesn't resolve): 503
 *   {@code SERVICE_UNAVAILABLE}, so a client knows to retry rather than report a bug.</li>
 *   <li>Spring's status errors, such as no route (404) or a response timeout (504): that status, coded by its name.</li>
 *   <li>Anything else: 500 {@code INTERNAL_ERROR}, logged with its stack trace.</li>
 * </ul>
 *
 * Runs before Boot's default handler (order -1).
 */
@Order(-2)
public class GatewayErrorHandler implements ErrorWebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GatewayErrorHandler.class);

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable error) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(error);
        }
        if (causedBy(error, ConnectException.class) || causedBy(error, UnknownHostException.class)) {
            log.warn("{} {}: the service is unreachable ({})", exchange.getRequest().getMethod(),
                    exchange.getRequest().getPath(), error.getMessage());
            return GatewayProblems.write(exchange, HttpStatus.SERVICE_UNAVAILABLE, "SERVICE_UNAVAILABLE",
                    "The service behind this path is not reachable right now. Try again shortly.");
        }
        if (error instanceof ResponseStatusException statusError) {
            HttpStatus status = HttpStatus.resolve(statusError.getStatusCode().value());
            if (status != null) {
                return GatewayProblems.write(exchange, status, status.name(),
                        statusError.getReason() != null ? statusError.getReason() : status.getReasonPhrase());
            }
        }
        log.error("Unhandled gateway error on {} {}", exchange.getRequest().getMethod(),
                exchange.getRequest().getPath(), error);
        return GatewayProblems.write(exchange, HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR",
                "Something went wrong on our side. Quote the requestId if you report it.");
    }

    private static boolean causedBy(Throwable error, Class<? extends Throwable> type) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (type.isInstance(cause)) {
                return true;
            }
        }
        return false;
    }
}
