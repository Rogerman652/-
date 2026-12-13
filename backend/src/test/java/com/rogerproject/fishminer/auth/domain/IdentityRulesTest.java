package com.rogerproject.fishminer.auth.domain;

import com.rogerproject.fishminer.common.web.Api;
import com.rogerproject.fishminer.common.web.ApiException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class IdentityRulesTest {
    @Test
    void preservesUnicodePasswordsAndNormalizesOnlyNames() {
        assertEquals("a123_b", IdentityRules.account("  A123_B  "));
        assertThrows(ApiException.class, () -> IdentityRules.account("King"));
        assertThrows(ApiException.class, () -> IdentityRules.account("abc"));
        assertEquals("𠀀云", IdentityRules.name("  𠀀云 "));
        assertThrows(ApiException.class, () -> IdentityRules.name("𠀀"));
        assertThrows(ApiException.class, () -> IdentityRules.name("文 字"));
        assertThrows(ApiException.class, () -> IdentityRules.name("ＡＢ"));
        String password = " " + "😺".repeat(10) + " ";
        assertEquals(password, IdentityRules.password(password, "password"));
        assertThrows(ApiException.class, () -> IdentityRules.password("😺".repeat(11), "password"));
        assertThrows(ApiException.class, () -> IdentityRules.password("x".repeat(65), "password"));
    }

    @Test
    void csrfIsBoundToSessionAndSecret() {
        Tokens tokens = new Tokens("a".repeat(32));
        String first = tokens.create();
        String second = tokens.create();
        String csrf = tokens.csrf(first);
        assertEquals(43, first.length());
        assertEquals(32, Tokens.hash(first).length);
        assertTrue(tokens.matches(first, csrf));
        assertFalse(tokens.matches(second, csrf));
        assertFalse(tokens.matches(first, null));
        assertFalse(new Tokens("b".repeat(32)).matches(first, csrf));
        assertThrows(IllegalStateException.class, () -> new Tokens("short"));
    }

    @Test
    void requestKeyRequiresCanonicalUuid() {
        UUID key = UUID.randomUUID();
        assertEquals(key, Api.requestId(key.toString()));
        assertThrows(ApiException.class, () -> Api.requestId("0-0-0-0-0"));
        assertThrows(ApiException.class, () -> Api.requestId(null));
    }
}
