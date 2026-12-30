package com.stormroyale;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LayoutRulesTest {
    @Test
    void acceptsUniqueInventorySlotsIncludingLastSlot() {
        int[] slots = new int[32];
        for (int i = 0; i < slots.length; i++) slots[i] = i == 31 ? 35 : i;
        assertTrue(LayoutRules.isValid(slots, 32));
    }

    @Test
    void rejectsDuplicateSlots() {
        assertFalse(LayoutRules.isValid(new int[]{0, 1, 1}, 3));
    }

    @Test
    void rejectsOutOfRangeSlotsAndMismatchedItemCounts() {
        assertFalse(LayoutRules.isValid(new int[]{0, 36}, 2));
        assertFalse(LayoutRules.isValid(new int[]{0, 1}, 3));
    }

    @Test
    void stormDamagePreservesZeroPhaseRateAndUsesBaselineOutsideShrinkPhases() {
        assertEquals(0.0, StormDamage.outsideHealthPerSecond(MatchPhase.SHRINKING_STORM, 0.5, 0.0, 4.0, 0.5, 0));
        assertEquals(1.0, StormDamage.outsideHealthPerSecond(MatchPhase.EXPANDING, 0.5, 8.0, 4.0, 0.5, 0));
        assertEquals(10.0, StormDamage.outsideHealthPerSecond(MatchPhase.FINAL_STORM, 0.5, 0.0, 4.0, 0.5, 30000));
    }
}
