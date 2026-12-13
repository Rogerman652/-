package com.rogerproject.fishminer.common.web;

import com.rogerproject.fishminer.settlement.domain.GameRejection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class Errors {
    private static final Logger LOG = LoggerFactory.getLogger(Errors.class);

    @ExceptionHandler(ApiException.class)
    public ResponseEntity<ApiResponse> business(ApiException error) {
        return Api.result(error.status(), error.code(), error.getMessage(), error.data());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, HttpMediaTypeNotSupportedException.class,
            ServletRequestBindingException.class, MethodArgumentTypeMismatchException.class})
    public ResponseEntity<ApiResponse> invalid() {
        return business(ApiException.invalid("request", "请检查字段、格式及请求类型"));
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiResponse> missing() {
        return Api.result(404, "RESOURCE_NOT_FOUND", "资源不存在", null);
    }

    @ExceptionHandler(GameRejection.class)
    public ResponseEntity<ApiResponse> game(GameRejection error) {
        if ("CONFIG_UNAVAILABLE".equals(error.code)) {
            return Api.result(503, error.code, "存档所需配置暂不可用", null);
        }
        return unexpected(error);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse> unexpected(Exception error) {
        var response = Api.result(500, "INTERNAL_ERROR", "服务异常，请稍后重试", null);
        // 异常消息可能含 SQL 参数、原始 JSON 等敏感内容。
        LOG.error("traceId={} errorClass={}", response.getBody().traceId(), error.getClass().getName());
        return response;
    }
}
