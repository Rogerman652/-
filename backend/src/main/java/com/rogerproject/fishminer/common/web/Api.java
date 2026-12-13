package com.rogerproject.fishminer.common.web;

import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class Api {
    private Api() {}

    public static UUID playerId() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof UUID player)) {
            throw ApiException.unauthenticated();
        }
        return player;
    }

    public static UUID requestId(String key) {
        try {
            if (key != null && key.length() == 36) {
                UUID id = UUID.fromString(key);
                if (id.toString().equalsIgnoreCase(key)) return id;
            }
        } catch (IllegalArgumentException ignored) {
            // 格式错误向调用方返回字段提示。
        }
        throw ApiException.invalid("Idempotency-Key", "操作标识必须是 UUID");
    }

    public static ResponseEntity<ApiResponse> ok(Object data) {
        return ok("操作成功", data);
    }

    public static ResponseEntity<ApiResponse> ok(String message, Object data) {
        return result(200, "OK", message, data);
    }

    public static ResponseEntity<ApiResponse> result(int status, String code, String message, Object data) {
        String traceId = UUID.randomUUID().toString();
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            attrs.getRequest().setAttribute("traceId", traceId);
            attrs.getRequest().setAttribute("businessCode", code);
        }
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new ApiResponse(code, message, data, System.currentTimeMillis(), traceId));
    }
}
