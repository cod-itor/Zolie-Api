package com.example.zolieapi.exception;

import lombok.Getter;

@Getter
public class ApiException extends RuntimeException {

    private final ErrorCode code;
    private final Long retryAfterSeconds;
    private final java.util.List<String> signInMethods;

    public ApiException(ErrorCode code) {
        this(code, code.getDefaultMessage(), null);
    }

    public ApiException(ErrorCode code, String message) {
        this(code, message, null);
    }

    public ApiException(ErrorCode code, String message, Long retryAfterSeconds) {
        this(code, message, retryAfterSeconds, null);
    }

    public ApiException(ErrorCode code, String message, Long retryAfterSeconds, java.util.List<String> signInMethods) {
        super(message);
        this.code = code;
        this.retryAfterSeconds = retryAfterSeconds;
        this.signInMethods = signInMethods == null || signInMethods.isEmpty() ? null : java.util.List.copyOf(signInMethods);
    }

    public static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND);
    }

    public static ApiException forbidden() {
        return new ApiException(ErrorCode.FORBIDDEN);
    }

    public static ApiException rule(String message) {
        return new ApiException(ErrorCode.RULE_VIOLATION, message);
    }

    public static ApiException invalid(String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message);
    }
}
