package com.navan.travel.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.UUID;

@RestControllerAdvice
class GlobalExceptionHandler {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record ApiError(String code, String message, UUID id) {}

    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiError> domain(ApiException ex) {
        return ResponseEntity.status(ex.status).body(new ApiError(ex.code, ex.getMessage(), ex.id));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiError> malformed() {
        return domain(ApiException.badRequest("Invalid JSON, field type, identifier or request parameter"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiError> invalidField(MethodArgumentNotValidException ex) {
        var error = ex.getBindingResult().getFieldError();
        return domain(ApiException.badRequest(error == null ? "Invalid request" :
                error.getField() + " " + error.getDefaultMessage()));
    }
}
