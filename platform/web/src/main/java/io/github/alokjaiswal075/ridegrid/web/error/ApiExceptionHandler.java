package io.github.alokjaiswal075.ridegrid.web.error;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.ArrayList;
import java.util.List;

/**
 * Turns every exception that reaches a controller into a Problem Details response with a {@code code}.
 *
 * <ul>
 *   <li>{@link ApiException}: its own status and code.</li>
 *   <li>Spring MVC's own exceptions (bad JSON, 404, 405...): handled by the superclass, then completed here.</li>
 *   <li>Bean validation failures: 400 {@code VALIDATION_FAILED} with an {@code errors} list.</li>
 *   <li>Spring Security's 401 and 403 exceptions (from {@code @PreAuthorize}): rethrown, so the security filter chain
 *   answers them the same way it answers a missing token.</li>
 *   <li>Anything else: 500 {@code INTERNAL_ERROR} with a generic detail. The stack trace goes to the log only.</li>
 * </ul>
 *
 * <p>It runs last ({@link Ordered#LOWEST_PRECEDENCE}). A service that maps its own domain exceptions declares an
 * advice with a higher precedence, otherwise the catch-all here would answer first.
 */
@RestControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ProblemDetail> handleApiException(ApiException ex, HttpServletRequest request) {
        ProblemDetail problem = Problems.of(ex.status(), ex.code(), ex.getMessage());
        return ResponseEntity.status(ex.status()).body(Problems.complete(problem, request));
    }

    /**
     * Without this, the catch-all below would turn a method-security denial into a 500. Rethrowing the same exception
     * tells Spring MVC this advice doesn't handle it, and Spring Security's ExceptionTranslationFilter takes over.
     */
    @ExceptionHandler({AccessDeniedException.class, AuthenticationException.class})
    public void rethrowSecurityException(RuntimeException ex) {
        throw ex;
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        ProblemDetail problem = Problems.of(HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR,
                "Something went wrong on our side. Quote the requestId if you report it.");
        return ResponseEntity.internalServerError().body(Problems.complete(problem, request));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldProblem> errors = new ArrayList<>();
        for (FieldError error : ex.getBindingResult().getFieldErrors()) {
            errors.add(new FieldProblem(error.getField(), error.getDefaultMessage()));
        }
        for (ObjectError error : ex.getBindingResult().getGlobalErrors()) {
            errors.add(new FieldProblem(error.getObjectName(), error.getDefaultMessage()));
        }
        return validationProblem(errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldProblem> errors = new ArrayList<>();
        ex.getParameterValidationResults().forEach(result -> {
            String name = result.getMethodParameter().getParameterName();
            result.getResolvableErrors().forEach(error -> errors.add(new FieldProblem(name, error.getDefaultMessage())));
        });
        return validationProblem(errors, headers, request);
    }

    /** Every problem built by the superclass passes through here, so this is where the RideGrid fields are added. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
        if (body == null) {
            body = ProblemDetail.forStatus(statusCode);
        }
        if (body instanceof ProblemDetail problem) {
            Problems.complete(problem, servletRequest(request));
        }
        return super.handleExceptionInternal(ex, body, headers, statusCode, request);
    }

    private ResponseEntity<Object> validationProblem(List<FieldProblem> errors, HttpHeaders headers,
                                                     WebRequest request) {
        ProblemDetail problem = Problems.of(HttpStatus.BAD_REQUEST, VALIDATION_FAILED,
                "The request has invalid fields.");
        problem.setProperty(Problems.ERRORS, errors);
        Problems.complete(problem, servletRequest(request));
        return ResponseEntity.badRequest().headers(headers).body(problem);
    }

    private static HttpServletRequest servletRequest(WebRequest request) {
        return request instanceof NativeWebRequest nativeRequest
                ? nativeRequest.getNativeRequest(HttpServletRequest.class)
                : null;
    }
}
