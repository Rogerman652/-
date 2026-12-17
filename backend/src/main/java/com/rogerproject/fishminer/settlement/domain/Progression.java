package com.rogerproject.fishminer.settlement.domain;

/** The same thresholds drive settlement and the progress shown by the client. */
public final class Progression {
    private Progression() {}

    static long totalArtXp() {
        long total = 0;
        for (int level = 1; level < 10; level++) total += requiredXp(true, false, false, level);
        return total;
    }

    public static long requiredXp(boolean art, boolean gathering, boolean mastery, int level) {
        if (level < 1) throw new IllegalArgumentException("Invalid level");
        if (art) return level >= 10 ? 0 : 10L * level;
        if (level >= 100) return 0;
        long square = (long) level * level;
        long required = gathering ? 3 * square + 20 : square + 5;
        return mastery ? required : 2 * required;
    }
}
