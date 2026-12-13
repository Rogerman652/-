package com.rogerproject.fishminer.settlement.persistence;

import java.util.Map;

public record StoredOperation(String action, byte[] hash, int status, String code, String message,
                              Map<String, Object> data) {}
