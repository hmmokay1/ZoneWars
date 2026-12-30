package com.stormroyale;

final class StormDamage {
    private StormDamage() {}

    static double outsideHealthPerSecond(MatchPhase phase, double baselineHeartsPerSecond,
                                         double phaseHealthPerSecond, double finalHeartsPerSecond,
                                         double escalationHeartsPer15Seconds, long finalElapsedMillis) {
        if (phase == MatchPhase.FINAL_STORM) {
            long intervals = Math.max(0, finalElapsedMillis / 15000);
            return (finalHeartsPerSecond + intervals * escalationHeartsPer15Seconds) * 2.0;
        }
        if (phase == MatchPhase.SHRINKING_STORM || phase == MatchPhase.MOVING_STORM)
            return phaseHealthPerSecond;
        return baselineHeartsPerSecond * 2.0;
    }
}
