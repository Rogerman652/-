package com.rogerproject.fishminer.settlement.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Counter-based random draws. Display cursors, request times and batch numbers never enter the hash. */
@FunctionalInterface
interface Draw {
    int roll(String seed, long number, String key);

    static String seed() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    static byte[] hash(String seed, String... fields) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(HexFormat.of().parseHex(seed), "HmacSHA256"));
            for (String field : fields) {
                byte[] bytes = field.getBytes(StandardCharsets.UTF_8);
                mac.update(ByteBuffer.allocate(4).putInt(bytes.length).array());
                mac.update(bytes);
            }
            return mac.doFinal();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    static int sample(String seed, long number, String key) {
        for (int retry = 0; ; retry++) {
            byte[] bytes = hash(seed, Long.toString(number), key, "0", Integer.toString(retry));
            long n = Integer.toUnsignedLong(ByteBuffer.wrap(bytes).getInt());
            if (n < 4_294_000_000L) return (int) (n % 1_000_000);
        }
    }
}
