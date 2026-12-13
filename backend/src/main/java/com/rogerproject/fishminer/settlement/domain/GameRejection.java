package com.rogerproject.fishminer.settlement.domain;

import java.util.Map;

public final class GameRejection extends RuntimeException {
    public final String code;
    public final Map<String,Object> data;

    public GameRejection(String code, String message, Map<String,Object> data) {
        super(message);
        this.code = code;
        this.data = data;
    }

    public GameRejection(String code, String message) { this(code, message, Map.of()); }
}
