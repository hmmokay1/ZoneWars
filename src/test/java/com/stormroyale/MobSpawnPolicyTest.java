package com.stormroyale;

import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MobSpawnPolicyTest {
    @Test
    void blocksHostileAndPassiveMobs() {
        assertTrue(MobSpawnPolicy.blocks(EntityType.ZOMBIE));
        assertTrue(MobSpawnPolicy.blocks(EntityType.COW));
        assertTrue(MobSpawnPolicy.blocks(EntityType.AXOLOTL));
    }

    @Test
    void allowsPlayersAndNonMobEntities() {
        assertFalse(MobSpawnPolicy.blocks(EntityType.PLAYER));
        assertFalse(MobSpawnPolicy.blocks(EntityType.ITEM));
        assertFalse(MobSpawnPolicy.blocks(EntityType.ARROW));
    }
}
