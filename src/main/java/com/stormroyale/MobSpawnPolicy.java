package com.stormroyale;

import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;

final class MobSpawnPolicy {
    private MobSpawnPolicy() {}

    static boolean blocks(EntityType type) {
        Class<? extends Entity> entityClass = type.getEntityClass();
        return entityClass != null && Mob.class.isAssignableFrom(entityClass);
    }

    static boolean blocks(Entity entity) {
        return entity instanceof Mob;
    }
}
