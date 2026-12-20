package com.nischay.exchange.api;

import com.nischay.exchange.auth.AuthExceptions.AuthenticationFailedException;
import com.nischay.exchange.auth.AuthExceptions.LoginRateLimitedException;
import com.nischay.exchange.auth.AuthExceptions.SelfDisableForbiddenException;
import com.nischay.exchange.auth.AuthExceptions.UserAlreadyExistsException;
import com.nischay.exchange.auth.AuthExceptions.UserNotFoundException;
import com.nischay.exchange.observability.CorrelationIdFilter;
import com.nischay.exchange.service.ServiceExceptions.IdempotencyConflictException;
import com.nischay.exchange.service.ServiceExceptions.InstrumentNotFoundException;
import com.nischay.exchange.service.ServiceExceptions.OrderAccessDeniedException;
import com.nischay.exchange.service.ServiceExceptions.OrderNotCancelableException;
import com.nischay.exchange.service.ServiceExceptions.OrderNotFoundException;
import com.nischay.exchange.service.ServiceExceptions.PartitionRecoveringException;
import com.nischay.exchange.service.ServiceExceptions.QueueFullException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Central RFC 9457 {@code application/problem+json} exception handler (ET-401).
 * Never leaks stack traces or internal exception details.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    @ExceptionHandler(ApiValidationException.class)
    public ResponseEntity<ProblemDetail> handleApiValidation(
            ApiValidationException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "Validation Failed", ex.getMessage(),
                "VALIDATION_FAILED", ex.errors(), request, null);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleBeanValidation(
            MethodArgumentNotValidException ex, HttpServletRequest request) {
        List<String> errors = ex.getBindingResult().getFieldErrors().stream()
                .map(fe -> fe.getField() + ": " + fe.getDefaultMessage())
                .toList();
        return build(HttpStatus.BAD_REQUEST, "Validation Failed",
                "Request body failed validation", "VALIDATION_FAILED", errors, request, null);
    }

    @ExceptionHandler({
            HttpMessageNotReadableException.class,
            MethodArgumentTypeMismatchException.class,
            MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<ProblemDetail> handleBadRequest(
            Exception ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "Validation Failed",
                "Malformed or incomplete request", "VALIDATION_FAILED", List.of(), request, null);
    }

    @ExceptionHandler(InstrumentNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleInstrumentNotFound(
            InstrumentNotFoundException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "Instrument Not Found", ex.getMessage(),
                "INSTRUMENT_NOT_FOUND", List.of(), request, null);
    }

    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleOrderNotFound(
            OrderNotFoundException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "Order Not Found", ex.getMessage(),
                "ORDER_NOT_FOUND", List.of(), request, null);
    }

    @ExceptionHandler(OrderAccessDeniedException.class)
    public ResponseEntity<ProblemDetail> handleOrderAccessDenied(
            OrderAccessDeniedException ex, HttpServletRequest request) {
        return build(HttpStatus.FORBIDDEN, "Order Access Denied", ex.getMessage(),
                "ORDER_ACCESS_DENIED", List.of(), request, null);
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    public ResponseEntity<ProblemDetail> handleIdempotencyConflict(
            IdempotencyConflictException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, "Idempotency Payload Mismatch", ex.getMessage(),
                "IDEMPOTENCY_PAYLOAD_MISMATCH", List.of(), request, null);
    }

    @ExceptionHandler(OrderNotCancelableException.class)
    public ResponseEntity<ProblemDetail> handleOrderNotCancelable(
            OrderNotCancelableException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, "Order Not Cancelable", ex.getMessage(),
                "ORDER_NOT_CANCELABLE", List.of(), request, null);
    }

    @ExceptionHandler(QueueFullException.class)
    public ResponseEntity<ProblemDetail> handleQueueFull(
            QueueFullException ex, HttpServletRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "1");
        return build(HttpStatus.TOO_MANY_REQUESTS, "Ingress Queue Full", ex.getMessage(),
                "INGRESS_QUEUE_FULL", List.of(), request, headers);
    }

    @ExceptionHandler(PartitionRecoveringException.class)
    public ResponseEntity<ProblemDetail> handlePartitionRecovering(
            PartitionRecoveringException ex, HttpServletRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "1");
        return build(HttpStatus.SERVICE_UNAVAILABLE, "Partition Recovering", ex.getMessage(),
                "PARTITION_RECOVERING", List.of(), request, headers);
    }

    @ExceptionHandler(AuthenticationFailedException.class)
    public ResponseEntity<ProblemDetail> handleAuthFailed(
            AuthenticationFailedException ex, HttpServletRequest request) {
        return build(HttpStatus.UNAUTHORIZED, "Authentication Failed", ex.getMessage(),
                "AUTHENTICATION_FAILED", List.of(), request, null);
    }

    @ExceptionHandler(LoginRateLimitedException.class)
    public ResponseEntity<ProblemDetail> handleLoginRateLimited(
            LoginRateLimitedException ex, HttpServletRequest request) {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "2");
        return build(HttpStatus.TOO_MANY_REQUESTS, "Too Many Login Attempts", ex.getMessage(),
                "LOGIN_RATE_LIMITED", List.of(), request, headers);
    }

    @ExceptionHandler(UserAlreadyExistsException.class)
    public ResponseEntity<ProblemDetail> handleUserAlreadyExists(
            UserAlreadyExistsException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, "User Already Exists", ex.getMessage(),
                "USER_ALREADY_EXISTS", List.of(), request, null);
    }

    @ExceptionHandler(UserNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleUserNotFound(
            UserNotFoundException ex, HttpServletRequest request) {
        return build(HttpStatus.NOT_FOUND, "User Not Found", ex.getMessage(),
                "USER_NOT_FOUND", List.of(), request, null);
    }

    @ExceptionHandler(SelfDisableForbiddenException.class)
    public ResponseEntity<ProblemDetail> handleSelfDisable(
            SelfDisableForbiddenException ex, HttpServletRequest request) {
        return build(HttpStatus.CONFLICT, "Action Forbidden", ex.getMessage(),
                "SELF_DISABLE_FORBIDDEN", List.of(), request, null);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ProblemDetail> handleUnexpected(
            Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Internal Server Error",
                "An unexpected error occurred", "INTERNAL_ERROR", List.of(), request, null);
    }

    static ProblemDetail createProblemDetail(
            HttpStatus status,
            String title,
            String detail,
            String errorCode,
            List<String> errors,
            HttpServletRequest request
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("urn:exchange-sim:error:" + errorCode));
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", errorCode);
        problem.setProperty("correlationId", currentCorrelationId(request));
        problem.setProperty("errors", errors == null ? List.of() : errors);
        return problem;
    }

    static String currentCorrelationId(HttpServletRequest request) {
        String mdc = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (mdc != null && !mdc.isBlank()) {
            return mdc;
        }
        String header = request.getHeader(CorrelationIdFilter.HEADER_NAME);
        return (header != null && !header.isBlank()) ? header : "";
    }

    private static ResponseEntity<ProblemDetail> build(
            HttpStatus status,
            String title,
            String detail,
            String errorCode,
            List<String> errors,
            HttpServletRequest request,
            HttpHeaders extraHeaders
    ) {
        ProblemDetail problem = createProblemDetail(status, title, detail, errorCode, errors, request);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(status).contentType(PROBLEM_JSON);
        if (extraHeaders != null) {
            builder.headers(extraHeaders);
        }
        return builder.body(problem);
    }
}
