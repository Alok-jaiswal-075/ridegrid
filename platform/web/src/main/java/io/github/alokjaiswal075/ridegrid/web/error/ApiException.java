package io.github.alokjaiswal075.ridegrid.web.error;

import org.springframework.http.HttpStatus;

import java.util.Objects;

/**
 * An expected failure that the client should see, with a stable machine-readable {@code code}.
 * Throw it from app services; {@link ApiExceptionHandler} turns it into a Problem Details response.
 *
 * <pre>{@code throw ApiException.conflict("EMAIL_TAKEN", "That email is already registered");}</pre>
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String code;

    /**
     * @param status the HTTP status to answer with
     * @param code   UPPER_SNAKE, for example {@code ACTIVE_TRIP_EXISTS}; clients branch on it, so never change one
     * @param detail a human-readable sentence for this occurrence
     */
    public ApiException(HttpStatus status, String code, String detail) {
        super(detail);
        this.status = Objects.requireNonNull(status, "status");
        this.code = Objects.requireNonNull(code, "code");
    }

    public static ApiException badRequest(String code, String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, code, detail);
    }

    public static ApiException unauthorized(String code, String detail) {
        return new ApiException(HttpStatus.UNAUTHORIZED, code, detail);
    }

    public static ApiException forbidden(String code, String detail) {
        return new ApiException(HttpStatus.FORBIDDEN, code, detail);
    }

    public static ApiException notFound(String code, String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, code, detail);
    }

    public static ApiException conflict(String code, String detail) {
        return new ApiException(HttpStatus.CONFLICT, code, detail);
    }

    public static ApiException unprocessable(String code, String detail) {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, code, detail);
    }

    public HttpStatus status() {
        return status;
    }

    public String code() {
        return code;
    }
}
