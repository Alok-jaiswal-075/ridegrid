package io.github.alokjaiswal075.ridegrid.trip.api;

import io.github.alokjaiswal075.ridegrid.trip.domain.IllegalTransitionException;
import io.github.alokjaiswal075.ridegrid.trip.domain.NotTripParticipantException;
import io.github.alokjaiswal075.ridegrid.web.error.Problems;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * trip-service's domain exceptions as problems. Ordered before the platform's handler, whose catch-all would
 * otherwise answer first.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TripExceptionHandler {

    public static final String ILLEGAL_TRIP_TRANSITION = "ILLEGAL_TRIP_TRANSITION";
    public static final String NOT_YOUR_TRIP = "NOT_YOUR_TRIP";
    public static final String CONCURRENT_UPDATE = "CONCURRENT_UPDATE";

    @ExceptionHandler(IllegalTransitionException.class)
    public ResponseEntity<ProblemDetail> illegalTransition(IllegalTransitionException e, HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, ILLEGAL_TRIP_TRANSITION, e.getMessage(), request);
    }

    @ExceptionHandler(NotTripParticipantException.class)
    public ResponseEntity<ProblemDetail> notParticipant(NotTripParticipantException e, HttpServletRequest request) {
        return problem(HttpStatus.FORBIDDEN, NOT_YOUR_TRIP, "Only this trip's driver can do that", request);
    }

    /** Two changes to one trip raced; the loser can simply read the trip again and retry. */
    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> concurrentUpdate(ObjectOptimisticLockingFailureException e,
                                                          HttpServletRequest request) {
        return problem(HttpStatus.CONFLICT, CONCURRENT_UPDATE, "The trip changed meanwhile; read it and retry",
                request);
    }

    private static ResponseEntity<ProblemDetail> problem(HttpStatus status, String code, String detail,
                                                         HttpServletRequest request) {
        return ResponseEntity.status(status).body(Problems.complete(Problems.of(status, code, detail), request));
    }
}
