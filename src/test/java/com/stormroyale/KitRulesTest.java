package com.stormroyale;

import org.bukkit.Material;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KitRulesTest {
    @Test
    void canonicalConsumableAmountsMatchZoneWarsRules() {
        assertEquals(64, KitRules.XP_BOTTLES_AMOUNT);
        assertEquals(5, KitRules.SPEED_POTIONS);
        assertEquals(5, KitRules.STRENGTH_POTIONS);
        assertEquals(5, KitRules.FIRE_RESISTANCE_POTIONS);
        assertEquals(4, KitRules.HEALING_POTIONS);
        assertEquals(4, KitRules.WEAVING_POTIONS);
        assertEquals(64, KitRules.WOOD_AMOUNT);
        assertEquals(Material.OAK_LOG, KitRules.WOOD_MATERIAL);
    }
}
