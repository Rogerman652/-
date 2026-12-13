package com.rogerproject.fishminer.auth.domain;

import com.rogerproject.fishminer.common.web.ApiException;
import java.util.Locale;

public final class IdentityRules {
    private IdentityRules() {}

    public static String account(String raw) {
        String normalized = raw == null ? "" : raw.strip();
        if (!normalized.matches("[A-Za-z0-9_]{4,24}")) {
            throw ApiException.invalid("account", "账号需为 4～24 位英文字母、数字或下划线");
        }
        return normalized.toLowerCase(Locale.ROOT);
    }

    public static String password(String value, String field) {
        int count = value == null ? 0 : value.codePointCount(0, value.length());
        if (count < 12 || count > 64 || value.codePoints().anyMatch(c -> Character.getType(c) == Character.SURROGATE)) {
            throw ApiException.invalid(field, "密码长度需为 12～64 个字符");
        }
        return value;
    }

    public static String name(String raw) {
        String normalized = raw == null ? "" : raw.strip();
        if (!normalized.matches("[\\p{IsHan}A-Za-z0-9]{2,12}")) {
            throw ApiException.invalid("name", "角色名需为 2～12 个汉字、英文字母或数字");
        }
        return normalized;
    }
}
