package com.stormroyale;

final class TestModeRules {
    private TestModeRules() {}

    static boolean canToggle(MatchPhase phase, boolean ready, boolean emptyQueue,
                             boolean noActiveMatch, boolean resetting, boolean countdownActive) {
        return ready && phase == MatchPhase.WAITING && emptyQueue && noActiveMatch
                && !resetting && !countdownActive;
    }

    static int minimumPlayers(int configuredMinimum, boolean enabled) {
        return enabled ? 1 : configuredMinimum;
    }

    static int queueCountdown(int configuredCountdown, int testCountdown, boolean enabled) {
        return enabled ? testCountdown : configuredCountdown;
    }

    static long scaledSeconds(long configuredSeconds, boolean enabled, double scale) {
        if (!enabled || configuredSeconds == 0) return configuredSeconds;
        return Math.max(1, Math.round(configuredSeconds * scale));
    }
}
