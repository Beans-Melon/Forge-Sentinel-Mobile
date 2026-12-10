package com.codelinecore.forgesentinel;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HubTapPairTest {
    @Test
    public void recognizesTwoQuickTapsInEitherHalf() {
        assertTrue(HubTapPair.matches(-1, 1000, -1, 1280));
        assertTrue(HubTapPair.matches(1, 1000, 1, 1550));
    }

    @Test
    public void ignoresOppositeSidesStaleTapsAndAnExpiredClock() {
        assertFalse(HubTapPair.matches(-1, 1000, 1, 1200));
        assertFalse(HubTapPair.matches(1, 1000, 1, 1551));
        assertFalse(HubTapPair.matches(1, 1000, 1, 999));
        assertFalse(HubTapPair.matches(0, 1000, 0, 1200));
    }
}
