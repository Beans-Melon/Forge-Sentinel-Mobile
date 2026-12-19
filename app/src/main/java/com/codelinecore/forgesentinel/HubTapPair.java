package com.codelinecore.forgesentinel;

final class HubTapPair {
    private static final long MAX_GAP_MILLIS = 550L;

    private HubTapPair() {}

    static boolean matches(int firstSide, long firstTime, int secondSide, long secondTime) {
        long gap = secondTime - firstTime;
        return (secondSide == -1 || secondSide == 1) && firstSide == secondSide
                && gap >= 0 && gap <= MAX_GAP_MILLIS;
    }
}
