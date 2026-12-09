package com.spotify.aidj.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.codec.DecodingException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ApiException.class)
    public Mono<ResponseEntity<Map<String, Object>>> handleApi(ApiException ex) {
        return Mono.just(ResponseEntity.status(ex.getStatus())
                .body(error(ex.getCode(), ex.getMessage(), null)));
    }

    @ExceptionHandler(WebExchangeBindException.class)
    public Mono<ResponseEntity<Map<String, Object>>> handleValidation(WebExchangeBindException ex) {
        List<Map<String, String>> details = ex.getFieldErrors().stream()
                .map(this::fieldError)
                .toList();
        String message = details.isEmpty()
                ? "Request validation failed"
                : details.get(0).get("field") + ": " + details.get(0).get("message");
        return Mono.just(ResponseEntity.badRequest()
                .body(error("validation_failed", message, details)));
    }

    @ExceptionHandler({ServerWebInputException.class, DecodingException.class})
    public Mono<ResponseEntity<Map<String, Object>>> handleBadInput(Exception ex) {
        return Mono.just(ResponseEntity.badRequest()
                .body(error("invalid_request", "Malformed or unreadable request body", null)));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public Mono<ResponseEntity<Map<String, Object>>> handleAccessDenied(AccessDeniedException ex) {
        return Mono.just(ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(error("forbidden", "You do not have permission to perform this action", null)));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public Mono<ResponseEntity<Map<String, Object>>> handleStatus(ResponseStatusException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String code = status == HttpStatus.NOT_FOUND ? "not_found" : "request_failed";
        String message = ex.getReason() == null ? status.getReasonPhrase() : ex.getReason();
        return Mono.just(ResponseEntity.status(status).body(error(code, message, null)));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<Map<String, Object>>> handleIllegalArgument(IllegalArgumentException ex) {
        return Mono.just(ResponseEntity.badRequest()
                .body(error("invalid_request", ex.getMessage(), null)));
    }

    @ExceptionHandler(Exception.class)
    public Mono<ResponseEntity<Map<String, Object>>> handleUnexpected(Exception ex) {
        log.error("Unhandled API error", ex);
        return Mono.just(ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(error("internal_error", "An unexpected error occurred", null)));
    }

    private Map<String, String> fieldError(FieldError error) {
        Map<String, String> detail = new LinkedHashMap<>();
        detail.put("field", error.getField());
        detail.put("message", error.getDefaultMessage() == null ? "invalid" : error.getDefaultMessage());
        return detail;
    }

    private Map<String, Object> error(String code, String message, Object details) {
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("code", code);
        inner.put("message", message);
        if (details != null) {
            inner.put("details", details);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", inner);
        return body;
    }
}
