package com.example.zolieapi.security;

import jakarta.servlet.http.HttpServletRequest;

public record RequestOrigin(String ip, String userAgent) {

    public static RequestOrigin of(HttpServletRequest request) {
        return new RequestOrigin(request.getRemoteAddr(), request.getHeader("User-Agent"));
    }
}
