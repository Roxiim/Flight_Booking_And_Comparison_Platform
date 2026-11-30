package com.flightplatform.backend.dto;

import java.time.LocalDateTime;
import java.util.List;

public record ApiErrorResponse(LocalDateTime timestamp, int status, String error, String code,
                               String message, String path, List<FieldError> fieldErrors) {
    public record FieldError(String field, String message) { }
}
