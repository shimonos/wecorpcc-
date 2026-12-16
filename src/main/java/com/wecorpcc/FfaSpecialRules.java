package com.wecorpcc;

/** Pure FFA rules. The live tracker must supply verified, deduplicated attempts. */
final class FfaSpecialRules {
    static final int REQUIRED_ATTEMPTS = 2;
    enum Attack { DWH, ELDER_MAUL, VOIDWAKER, HALBERD, OTHER }

    private FfaSpecialRules() {}

    static int remaining(boolean required, int dwh, int maul) {
        if (!required) return 0;
        long combined = (long) Math.max(0, dwh) + Math.max(0, maul);
        return (int) Math.max(0L, REQUIRED_ATTEMPTS - combined);
    }

    static String violation(boolean required, boolean allowVoidwaker,
                            boolean allowHalberd, Attack attack) {
        if (required) return null;
        if (attack == Attack.VOIDWAKER && !allowVoidwaker) return "Voidwaker spec";
        if (attack == Attack.HALBERD && !allowHalberd) return "Halberd spec";
        return null;
    }
}
