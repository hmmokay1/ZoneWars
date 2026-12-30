package com.stormroyale;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TestModeRulesTest {
    @Test
    void onlyReadyCompletelyIdleStateAllowsToggle() {
        assertTrue(TestModeRules.canToggle(MatchPhase.WAITING, true, true, true, false, false));
        assertFalse(TestModeRules.canToggle(MatchPhase.COUNTDOWN, true, true, true, false, false));
        assertFalse(TestModeRules.canToggle(MatchPhase.WAITING, false, true, true, false, false));
        assertFalse(TestModeRules.canToggle(MatchPhase.WAITING, true, false, true, false, false));
        assertFalse(TestModeRules.canToggle(MatchPhase.WAITING, true, true, false, false, false));
        assertFalse(TestModeRules.canToggle(MatchPhase.WAITING, true, true, true, true, false));
        assertFalse(TestModeRules.canToggle(MatchPhase.WAITING, true, true, true, false, true));
    }

    @Test
    void testModeChangesMinimumAndCountdownWithoutChangingProductionSettings() {
        assertEquals(1, TestModeRules.minimumPlayers(2, true));
        assertEquals(2, TestModeRules.minimumPlayers(2, false));
        assertEquals(5, TestModeRules.queueCountdown(30, 5, true));
        assertEquals(30, TestModeRules.queueCountdown(30, 5, false));
    }

    @Test
    void phaseTimingScaleShortensNonzeroDurationsAndLeavesProductionUntouched() {
        assertEquals(12, TestModeRules.scaledSeconds(120, true, 0.1));
        assertEquals(1, TestModeRules.scaledSeconds(1, true, 0.1));
        assertEquals(0, TestModeRules.scaledSeconds(0, true, 0.1));
        assertEquals(120, TestModeRules.scaledSeconds(120, false, 0.1));
    }
}
