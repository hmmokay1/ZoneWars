package com.stormroyale;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LootRulesTest {
    @Test
    void lootTableOnlyAllowsRequestedTypesAndSmallLogStacks() {
        assertEquals(8, LootRules.OAK_LOG_MIN);
        assertEquals(16, LootRules.OAK_LOG_MAX);
        assertTrue(LootRules.SUPPORTED_KEYS.containsAll(
                java.util.Set.of("STRENGTH", "SPEED", "HEALTH", "WEAVING", "OAK_LOG")));
        assertEquals(5, LootRules.SUPPORTED_KEYS.size());
    }
}
