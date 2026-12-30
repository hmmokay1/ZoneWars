package com.stormroyale;

import java.util.Set;

final class LootRules {
    static final int OAK_LOG_MIN = 8;
    static final int OAK_LOG_MAX = 16;
    static final Set<String> SUPPORTED_KEYS = Set.of(
            "STRENGTH", "SPEED", "HEALTH", "WEAVING", "OAK_LOG");

    private LootRules() {}
}
