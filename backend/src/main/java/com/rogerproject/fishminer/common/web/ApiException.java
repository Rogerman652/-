package com.rogerproject.fishminer.common.web;

import java.util.Map;

public final class ApiException extends RuntimeException {
    private final int status;
    private final String code;
    private final Object data;

    public ApiException(int status, String code, String message) {
        this(status, code, message, null);
    }

    public ApiException(int status, String code, String message, Object data) {
        super(message);
        this.status = status;
        this.code = code;
        this.data = data;
    }

    public int status() { return status; }
    public String code() { return code; }
    public Object data() { return data; }

    public static ApiException invalid(String field, String hint) {
        return new ApiException(400, "INVALID_INPUT", hint, Map.of("fields", Map.of(field, hint)));
    }

    public static ApiException unauthenticated() {
        return new ApiException(401, "AUTH_REQUIRED", "请先登录");
    }
}
