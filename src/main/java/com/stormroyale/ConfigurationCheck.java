package com.stormroyale;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.Material;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ConfigurationCheck {
    private ConfigurationCheck() {}

    static List<String> validate(JavaPlugin plugin) {
        return validate(plugin.getConfig());
    }

    static List<String> validate(FileConfiguration c) {
        List<String> errors = new ArrayList<>();
        String lobby = c.getString("worlds.lobby", "");
        String template = c.getString("worlds.template", "");
        String runtime = c.getString("worlds.runtime", "");
        if (lobby.isBlank() || template.isBlank() || runtime.isBlank()) errors.add("All three world names are required.");
        for (String name : java.util.Arrays.asList(lobby, template, runtime))
            if (name.length() > 64 || !name.matches("[A-Za-z0-9._-]+") || name.equals(".") || name.equals(".."))
                errors.add("World names must be safe single folder names.");
        if (lobby.equalsIgnoreCase(template) || lobby.equalsIgnoreCase(runtime) || template.equalsIgnoreCase(runtime))
            errors.add("Lobby, template, and runtime worlds must be distinct.");
        int min = c.getInt("queue.minimum-players", 2);
        int max = c.getInt("queue.maximum-players", 8);
        if (min < 2 || max < min || max > 32) errors.add("Queue bounds must satisfy 2 <= minimum <= maximum <= 32.");
        if (c.getInt("lobby-items.kit-editor-slot", 9) < 1 || c.getInt("lobby-items.kit-editor-slot", 9) > 36
                || c.getInt("lobby-items.queue-slot", 5) < 1 || c.getInt("lobby-items.queue-slot", 5) > 36)
            errors.add("Lobby item slots use human numbering from 1 through 36.");
        if (c.getInt("lobby-items.kit-editor-slot", 9) == c.getInt("lobby-items.queue-slot", 5))
            errors.add("Lobby editor and queue items must use different slots.");
        ConfigurationSection minBound = c.getConfigurationSection("arena.bounds.min");
        ConfigurationSection maxBound = c.getConfigurationSection("arena.bounds.max");
        if (minBound == null || maxBound == null) {
            errors.add("arena.bounds.min and arena.bounds.max are required.");
        } else {
            for (String axis : List.of("x", "y", "z")) {
                if (minBound.getInt(axis, Integer.MAX_VALUE) >= maxBound.getInt(axis, Integer.MIN_VALUE))
                    errors.add("Arena bounds must have min < max for " + axis + ".");
            }
            validateCoordinates(c.getMapList("arena.spawns"), minBound, maxBound, false, "arena.spawns", errors);
            List<Map<?, ?>> chests = c.getMapList("arena.loot-chests");
            if (chests.size() < 8 || chests.size() > 12)
                errors.add("Configure 8-12 arena.loot-chests positions.");
            validateCoordinates(chests, minBound, maxBound, true, "arena.loot-chests", errors);
        }
        double diameter = c.getDouble("arena.border.diameter", 0);
        if (!Double.isFinite(diameter) || diameter <= 8 || diameter > 59000)
            errors.add("Arena border diameter must be greater than 8 and at most 59000.");
        double centerX = c.getDouble("arena.border.center-x");
        double centerZ = c.getDouble("arena.border.center-z");
        int expansions = c.getInt("storm.expansions.max-expansions", 8);
        double increment = c.getDouble("storm.expansions.increment", 24);
        if (expansions < 1 || expansions > 16 || !Double.isFinite(increment) || increment <= 0
                || c.getLong("storm.expansions.interval-seconds", 0) < 1
                || c.getLong("storm.expansions.interval-seconds", 0) > 86400
                || c.getLong("storm.expansions.transition-seconds", 0) < 1
                || c.getLong("storm.expansions.transition-seconds", 0) > Integer.MAX_VALUE / 20L
                || c.getLong("storm.expansions.interval-seconds", 0) < c.getLong("storm.expansions.transition-seconds", 0)
                || c.getLong("storm.expansions.grace-before-shrink-seconds", -1) < 0
                || c.getLong("storm.expansions.grace-before-shrink-seconds", -1) > 86400
                || c.getLong("storm.expansions.grace-before-shrink-seconds", -1) > Integer.MAX_VALUE / 20L)
            errors.add("Expansion count, increment, interval, and transition must be positive and bounded.");
        double finalExpansion = diameter + Math.max(0, expansions) * Math.max(0, increment);
        for (Map<?, ?> spawn : c.getMapList("arena.spawns")) {
            try {
                Number x = coordinate(spawn.get("x")), z = coordinate(spawn.get("z"));
                double safeHalf = diameter / 2.0 - 4.0;
                if (Math.abs(x.doubleValue() - centerX) > safeHalf
                        || Math.abs(z.doubleValue() - centerZ) > safeHalf)
                    errors.add("Configured arena spawns must be inside the initial border with a 4-block margin.");
            } catch (IllegalArgumentException ignored) {
                // Coordinate shape and bounds errors are reported by validateCoordinates.
            }
        }
        double chestSafeHalf = diameter / 2.0 - 1.0;
        for (Map<?, ?> chest : c.getMapList("arena.loot-chests")) {
            try {
                Number x = coordinate(chest.get("x")), z = coordinate(chest.get("z"));
                if (Math.abs(x.doubleValue() + 0.5 - centerX) > chestSafeHalf
                        || Math.abs(z.doubleValue() + 0.5 - centerZ) > chestSafeHalf)
                    errors.add("Configured loot chests must be inside the initial WorldBorder.");
            } catch (IllegalArgumentException ignored) {
                // Coordinate shape and bounds errors are reported by validateCoordinates.
            }
        }
        if (minBound != null && maxBound != null) {
            double half = finalExpansion / 2.0;
            if (centerX - half < minBound.getInt("x") || centerX + half > maxBound.getInt("x")
                    || centerZ - half < minBound.getInt("z") || centerZ + half > maxBound.getInt("z"))
                errors.add("The entire maximum expansion border must fit inside the configured arena bounds.");
        }
        if (!Double.isFinite(finalExpansion) || finalExpansion > 59000)
            errors.add("The maximum expanded border diameter must be finite and at most 59000.");
        if (c.getInt("queue.countdown-seconds", 0) < 1 || c.getInt("queue.countdown-seconds", 0) > 3600
                || c.getInt("queue.grace-seconds", -1) < 0 || c.getInt("queue.grace-seconds", -1) > 1800)
            errors.add("Queue countdown must be positive and grace duration nonnegative.");
        if (c.getInt("queue.maximum-players", 0) > 32 || c.getInt("queue.ending-seconds", -1) < 0
                || c.getInt("queue.ending-seconds", -1) > 300 || c.getInt("queue.max-match-seconds", 0) < 1
                || c.getInt("queue.max-match-seconds", 0) > 86400)
            errors.add("Match time settings are outside safe limits.");
        Object testCountdown = c.get("test-mode.queue-countdown-seconds", 5);
        Object testTimingScale = c.get("test-mode.phase-timing-scale", 0.1);
        if (!(testCountdown instanceof Number countdownValue)
                || countdownValue.doubleValue() != countdownValue.intValue()
                || countdownValue.intValue() < 5 || countdownValue.intValue() > 3600)
            errors.add("test-mode.queue-countdown-seconds must be a whole number from 5 through 3600.");
        if (!(testTimingScale instanceof Number timingScale)
                || !Double.isFinite(timingScale.doubleValue())
                || timingScale.doubleValue() < 0.05 || timingScale.doubleValue() > 1.0)
            errors.add("test-mode.phase-timing-scale must be finite and between 0.05 and 1.0.");
        if (c.getInt("loot.per-player-limit", 0) < 1 || c.getInt("loot.per-player-limit", 0) > 36)
            errors.add("loot.per-player-limit must be between 1 and 36.");
        if (c.getInt("storm.cleanup.batch-size", 0) < 1 || c.getInt("storm.cleanup.batch-size", 0) > 4096
                || c.getInt("storm.cleanup.interval-seconds", 0) < 35
                || c.getInt("storm.cleanup.interval-seconds", 0) > 3600)
            errors.add("Cleanup batch size must be positive and interval at least 35 seconds.");
        double speed = c.getDouble("storm.moving.speed-blocks-per-second", 0);
        int rotations = c.getInt("storm.moving.rotations", 0);
        double waypointMin = c.getDouble("storm.moving.waypoint-min-distance", 0);
        double waypointMax = c.getDouble("storm.moving.waypoint-max-distance", 0);
        if (!Double.isFinite(speed) || speed < 1.5 || speed > 3 || rotations < 2 || rotations > 4
                || !Double.isFinite(waypointMin) || !Double.isFinite(waypointMax)
                || waypointMin < 16 || waypointMax > 32 || waypointMin > waypointMax)
            errors.add("Moving storm requires speed 1.5-3 blocks/second, 2-4 rotations, and 16-32 block waypoints.");
        double separation = c.getDouble("arena.minimum-spawn-separation", 0);
        if (c.getInt("arena.vertical.min-y", 0) >= c.getInt("arena.vertical.max-y", 0)
                || c.getInt("arena.vertical.max-underground-depth", 0) < 1
                || c.getInt("arena.vertical.warning-seconds", 0) < 0
                || !Double.isFinite(separation) || separation <= 0 || separation > 256
                || c.getInt("arena.spawn-search-attempts", 0) < 1 || c.getInt("arena.spawn-search-attempts", 0) > 10000)
            errors.add("Vertical limits, spawn separation, and bounded spawn search settings are invalid.");
        if (!Double.isFinite(centerX) || !Double.isFinite(centerZ))
            errors.add("Arena border center coordinates must be finite.");
        if (Math.abs(centerX) > 29_999_984 || Math.abs(centerZ) > 29_999_984)
            errors.add("Arena border center coordinates exceed the supported world limit.");
        double borderBuffer = c.getDouble("storm.border-damage-buffer", 0);
        if (!Double.isFinite(borderBuffer) || borderBuffer < 0 || borderBuffer > 59000)
            errors.add("Storm border damage buffer must be finite and between 0 and 59000 blocks.");
        Material wood = Material.matchMaterial(c.getString("kit.wood-material", "OAK_LOG"));
        if (wood == null || wood != KitRules.WOOD_MATERIAL)
            errors.add("kit.wood-material must be OAK_LOG.");
        long lootWeightTotal = 0;
        java.util.Set<String> supportedLootKeys = LootRules.SUPPORTED_KEYS;
        for (var entry : c.getConfigurationSection("loot.potions") == null
                ? java.util.Collections.<String, Object>emptyMap().entrySet()
                : c.getConfigurationSection("loot.potions").getValues(false).entrySet()) {
            if (!supportedLootKeys.contains(entry.getKey())) {
                errors.add("Unsupported loot potion type: " + entry.getKey());
                continue;
            }
            if (!(entry.getValue() instanceof Number n) || n.doubleValue() != n.intValue() || n.intValue() < 0 || n.intValue() > 1000000)
                errors.add("Loot potion weights must be nonnegative integers.");
            else lootWeightTotal += n.intValue();
        }
        if (lootWeightTotal <= 0) errors.add("At least one loot potion must have a positive weight.");
        List<Map<?, ?>> phases = c.getMapList("storm.phases");
        double lastPhaseDiameter = phases.size() == 5 && phases.get(4).get("diameter") instanceof Number lastDiameter
                ? lastDiameter.doubleValue() : 32;
        if (phases.size() != 5) errors.add("Exactly five shrinking storm phases are required.");
        double previousSize = Double.POSITIVE_INFINITY;
        for (var phase : phases) {
            Object wait = phase.get("wait"), duration = phase.get("duration"), size = phase.get("diameter"), damage = phase.get("damage-hearts-per-second");
            if (!(wait instanceof Number) || !(duration instanceof Number) || !(size instanceof Number) || !(damage instanceof Number)
                    || !Double.isFinite(((Number) wait).doubleValue()) || !Double.isFinite(((Number) duration).doubleValue())
                    || ((Number) wait).doubleValue() != ((Number) wait).longValue()
                    || ((Number) duration).doubleValue() != ((Number) duration).longValue()
                    || ((Number) wait).intValue() < 0 || ((Number) duration).intValue() < 1
                    || ((Number) size).doubleValue() < 4 || ((Number) damage).doubleValue() < 0
                    || ((Number) size).doubleValue() >= previousSize
                    || ((Number) size).doubleValue() > finalExpansion
                    || ((Number) duration).longValue() > Integer.MAX_VALUE / 20L
                    || ((Number) wait).longValue() > 86400
                    || ((Number) duration).longValue() > 86400
                    || !Double.isFinite(((Number) size).doubleValue())
                    || !Double.isFinite(((Number) damage).doubleValue())
                    || ((Number) damage).doubleValue() > 1000) {
                errors.add("Every storm phase needs nonnegative wait/damage and positive duration/diameter.");
                break;
            }
            previousSize = ((Number) size).doubleValue();
        }
        if (!Double.isFinite(c.getDouble("storm.final.diameter", 0))
                || c.getDouble("storm.final.diameter", 0) < 4
                || c.getDouble("storm.final.diameter", 0) >= lastPhaseDiameter
                || c.getLong("storm.final.duration-seconds", 0) < 1
                || c.getLong("storm.final.duration-seconds", 0) > Integer.MAX_VALUE / 20L
                || c.getDouble("storm.final.damage-hearts-per-second", 0) < 0
                || c.getDouble("storm.final.damage-increase-hearts-per-15-seconds", 0) < 0)
            errors.add("Final storm diameter, duration, and damage are invalid.");
        if (c.getDouble("storm.final.damage-hearts-per-second", 0) > 1000
                || c.getDouble("storm.final.damage-increase-hearts-per-15-seconds", 0) > 1000
                || c.getDouble("storm.outside-damage-hearts-per-second", 0.5) < 0
                || c.getDouble("storm.underground-damage-hearts-per-second", 0) < 0
                || c.getDouble("storm.outside-damage-hearts-per-second", 0.5) > 1000
                || c.getDouble("storm.underground-damage-hearts-per-second", 0) > 1000
                || !Double.isFinite(c.getDouble("storm.final.damage-hearts-per-second", 0))
                || !Double.isFinite(c.getDouble("storm.final.damage-increase-hearts-per-15-seconds", 0))
                || !Double.isFinite(c.getDouble("storm.outside-damage-hearts-per-second", 0.5))
                || !Double.isFinite(c.getDouble("storm.underground-damage-hearts-per-second", 0)))
            errors.add("Storm damage rates must be between zero and 1000 hearts per second.");
        return errors;
    }

    private static void validateCoordinates(List<Map<?, ?>> points, ConfigurationSection min, ConfigurationSection max,
                                            boolean integral, String path, List<String> errors) {
        if (points.size() > 256) {
            errors.add(path + " has too many positions.");
            return;
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Map<?, ?> point : points) {
            try {
                Number x = coordinate(point.get("x")), y = coordinate(point.get("y")), z = coordinate(point.get("z"));
                if (y.doubleValue() != y.intValue())
                    throw new IllegalArgumentException("y coordinates must be integers");
                if (integral && (x.doubleValue() != x.intValue() || y.doubleValue() != y.intValue() || z.doubleValue() != z.intValue()))
                    throw new IllegalArgumentException("loot chest coordinates must be integers");
                if (x.doubleValue() < min.getInt("x") || x.doubleValue() > max.getInt("x")
                        || y.doubleValue() < min.getInt("y") || y.doubleValue() > max.getInt("y")
                        || z.doubleValue() < min.getInt("z") || z.doubleValue() > max.getInt("z"))
                    throw new IllegalArgumentException("coordinate is outside arena bounds");
                String key = x + ":" + y + ":" + z;
                if (!seen.add(key)) throw new IllegalArgumentException("duplicate coordinate");
            } catch (IllegalArgumentException ex) {
                errors.add("Invalid " + path + " entry: " + ex.getMessage());
                return;
            }
        }
    }

    private static Number coordinate(Object value) {
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue()))
            throw new IllegalArgumentException("x, y, and z must be finite numbers");
        return number;
    }
}
