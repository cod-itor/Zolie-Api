package com.example.zolieapi.exception;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ErrorResponse(int status, String code, String message, List<String> signInMethods) {

    public static ErrorResponse of(ErrorCode code, String message) {
        return new ErrorResponse(code.getStatus().value(), code.name(), message, null);
    }

    public static ResponseEntity<ErrorResponse> entity(ErrorCode code, String message) {
        return ResponseEntity.status(code.getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(of(code, message));
    }

    public static ResponseEntity<ErrorResponse> entity(ApiException e) {
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(e.getCode().getStatus())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (e.getRetryAfterSeconds() != null) {
            builder.header(HttpHeaders.RETRY_AFTER, String.valueOf(e.getRetryAfterSeconds()));
        }
        return builder.body(new ErrorResponse(e.getCode().getStatus().value(), e.getCode().name(), e.getMessage(),
                e.getSignInMethods()));
    }

    public String toJson() {
        return "{\"status\":%d,\"code\":\"%s\",\"message\":\"%s\"}".formatted(status, code, message.replace("\"", "'"));
    }
}
