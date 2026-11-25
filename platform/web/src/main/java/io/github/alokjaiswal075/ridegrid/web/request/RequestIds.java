package io.github.alokjaiswal075.ridegrid.web.request;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Names and helpers for the request id that follows one call through the gateway and every service it reaches.
 */
public final class RequestIds {

    public static final String HEADER = "X-Request-Id";
    public static final String MDC_KEY = "requestId";
    public static final String ATTRIBUTE = RequestIds.class.getName() + ".requestId";

    /** What an incoming id may look like. Anything else is replaced, so a client can't inject text into the logs. */
    private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9._:-]{1,64}");

    private RequestIds() {
    }

    public static String generate() {
        return UUID.randomUUID().toString();
    }

    /** The incoming id if it's well formed, otherwise a new one. */
    public static String acceptOrGenerate(String incoming) {
        return incoming != null && ACCEPTED.matcher(incoming).matches() ? incoming : generate();
    }

    /** The id of the current request, from the request attribute, falling back to the logging context. */
    public static String of(HttpServletRequest request) {
        if (request != null && request.getAttribute(ATTRIBUTE) instanceof String id) {
            return id;
        }
        return MDC.get(MDC_KEY);
    }
}
