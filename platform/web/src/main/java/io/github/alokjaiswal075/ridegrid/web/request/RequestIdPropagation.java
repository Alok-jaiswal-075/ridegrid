package io.github.alokjaiswal075.ridegrid.web.request;

import org.slf4j.MDC;
import org.springframework.http.client.ClientHttpRequestInterceptor;

/**
 * Carries the current request id onto outgoing HTTP calls, so a call from one service to another shows up under
 * the same id in both logs.
 */
public final class RequestIdPropagation {

    private RequestIdPropagation() {
    }

    /** For {@code RestClient.Builder#requestInterceptor}: adds {@code X-Request-Id} when the caller has one. */
    public static ClientHttpRequestInterceptor interceptor() {
        return (request, body, execution) -> {
            String requestId = MDC.get(RequestIds.MDC_KEY);
            if (requestId != null && !request.getHeaders().containsHeader(RequestIds.HEADER)) {
                request.getHeaders().set(RequestIds.HEADER, requestId);
            }
            return execution.execute(request, body);
        };
    }
}
