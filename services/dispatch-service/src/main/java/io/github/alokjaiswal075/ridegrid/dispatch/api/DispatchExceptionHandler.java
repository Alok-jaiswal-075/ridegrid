package io.github.alokjaiswal075.ridegrid.dispatch.api;

import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverServiceException;
import io.github.alokjaiswal075.ridegrid.dispatch.app.OfferClosedException;
import io.github.alokjaiswal075.ridegrid.web.error.Problems;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** dispatch-service's own failures as problems, ahead of the platform's catch-all. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class DispatchExceptionHandler {

    public static final String OFFER_CLOSED = "OFFER_CLOSED";
    public static final String DRIVER_SERVICE_UNAVAILABLE = "DRIVER_SERVICE_UNAVAILABLE";

    @ExceptionHandler(OfferClosedException.class)
    public ResponseEntity<ProblemDetail> offerClosed(OfferClosedException e, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, OFFER_CLOSED, "This offer is no longer open", request);
    }

    /** The offer is untouched, so the driver can simply try again. */
    @ExceptionHandler(DriverServiceException.class)
    public ResponseEntity<ProblemDetail> driverServiceDown(DriverServiceException e, HttpServletRequest request) {
        return problem(HttpStatus.SERVICE_UNAVAILABLE, DRIVER_SERVICE_UNAVAILABLE,
                "Couldn't confirm with the driver service; try again", request);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail,
                                                         HttpServletRequest request) {
        return ResponseEntity.status(status).body(Problems.complete(Problems.of(status, code, detail), request));
    }
}
