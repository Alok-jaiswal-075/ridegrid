package io.github.alokjaiswal075.ridegrid.web.error;

import io.github.alokjaiswal075.ridegrid.web.request.RequestIds;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Builds RideGrid's RFC 9457 Problem Details: the standard fields plus {@code code} and {@code requestId}.
 * Public so that a service's own exception handler (and the security entry points) produce the same shape.
 */
public final class Problems {

    public static final String TYPE_BASE = "https://ridegrid.dev/problems/";
    public static final String CODE = "code";
    public static final String REQUEST_ID = "requestId";
    public static final String ERRORS = "errors";

    private Problems() {
    }

    public static ProblemDetail of(HttpStatusCode status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(typeFor(code));
        problem.setProperty(CODE, code);
        return problem;
    }

    /** {@code ACTIVE_TRIP_EXISTS} becomes {@code https://ridegrid.dev/problems/active-trip-exists}. */
    public static URI typeFor(String code) {
        return URI.create(TYPE_BASE + code.toLowerCase(Locale.ROOT).replace('_', '-'));
    }

    /** The code for a problem nobody gave one, such as a 405 from Spring MVC: the status name, e.g. NOT_FOUND. */
    public static String defaultCode(HttpStatusCode status) {
        HttpStatus known = HttpStatus.resolve(status.value());
        return known != null ? known.name() : "HTTP_" + status.value();
    }

    /** Fills in whatever is missing (code, type, requestId) on a problem that Spring or a handler created. */
    public static ProblemDetail complete(ProblemDetail problem, HttpServletRequest request) {
        Object code = problem.getProperties() == null ? null : problem.getProperties().get(CODE);
        if (code == null) {
            code = defaultCode(HttpStatusCode.valueOf(problem.getStatus()));
            problem.setProperty(CODE, code);
        }
        if (problem.getType() == null || URI.create("about:blank").equals(problem.getType())) {
            problem.setType(typeFor(code.toString()));
        }
        if (problem.getInstance() == null && request != null) {
            problem.setInstance(URI.create(request.getRequestURI()));
        }
        String requestId = RequestIds.of(request);
        if (requestId != null) {
            problem.setProperty(REQUEST_ID, requestId);
        }
        return problem;
    }

    /**
     * The problem as a flat JSON object, extension fields next to the standard ones, for code that writes the body
     * itself (the security handlers run outside Spring MVC's message converters).
     */
    public static Map<String, Object> toMap(ProblemDetail problem) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", problem.getType().toString());
        body.put("title", problem.getTitle());
        body.put("status", problem.getStatus());
        if (problem.getDetail() != null) {
            body.put("detail", problem.getDetail());
        }
        if (problem.getInstance() != null) {
            body.put("instance", problem.getInstance().toString());
        }
        if (problem.getProperties() != null) {
            body.putAll(problem.getProperties());
        }
        return body;
    }
}
