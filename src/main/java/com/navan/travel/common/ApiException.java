package com.navan.travel.common;

import org.springframework.http.HttpStatus;
import java.util.UUID;

public class ApiException extends RuntimeException {
    final HttpStatus status;
    final String code;
    final UUID id;

    private ApiException(HttpStatus status, String code, String message, UUID id) {
        super(message);
        this.status = status;
        this.code = code;
        this.id = id;
    }

    public static ApiException badRequest(String message) {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", message, null);
    }

    public static ApiException missing(String resource, UUID id) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", resource + " not found", id);
    }

    public static ApiException conflict(String code, String message) {
        return new ApiException(HttpStatus.CONFLICT, code, message, null);
    }

    public static ApiException duplicate(UUID id) {
        return new ApiException(HttpStatus.CONFLICT, "DUPLICATE_EXTERNAL_ID", "Transaction already exists", id);
    }

    public static ApiException retryLater() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "RETRY_LATER", "Concurrent deletion, please retry", null);
    }
}
