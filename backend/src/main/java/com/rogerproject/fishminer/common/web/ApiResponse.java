package com.rogerproject.fishminer.common.web;

public record ApiResponse(String code, String message, Object data, long serverTimeMs, String traceId) {}
