package com.stormroyale;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ConfigResourceTest {
    @Test
    void bundledConfigParsesAndContainsAllFiveShrinkPhases() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/config.yml")) {
            assertNotNull(stream);
            YamlConfiguration config = new YamlConfiguration();
            config.loadFromString(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            assertNotNull(config.getConfigurationSection("arena.bounds.min"));
            assertNotNull(config.getConfigurationSection("arena.bounds.max"));
            var phases = config.getMapList("storm.phases");
            assertEquals(5, phases.size());
            assertEquals(8, config.getInt("queue.maximum-players"));
            assertEquals(8, config.getInt("storm.expansions.max-expansions"));
            assertEquals(5, config.getInt("lobby-items.queue-slot"));
            assertEquals(9, config.getInt("lobby-items.kit-editor-slot"));
            assertEquals("&8[&bZoneWars&8] ", config.getString("messages.prefix"));
            assertEquals("&6{winner} wins ZoneWars!", config.getString("messages.winner"));
            assertEquals("OAK_LOG", config.getString("kit.wood-material"));
            assertEquals(30, config.getInt("loot.potions.STRENGTH"));
            assertEquals(30, config.getInt("loot.potions.SPEED"));
            assertEquals(25, config.getInt("loot.potions.HEALTH"));
            assertEquals(15, config.getInt("loot.potions.WEAVING"));
            assertEquals(15, config.getInt("loot.potions.OAK_LOG"));
            assertTrue(config.getDouble("storm.final.diameter") < ((Number) phases.get(4).get("diameter")).doubleValue());
        }
    }

    @Test
    void validatorRejectsExpansionTransitionsThatOverlap() throws Exception {
        YamlConfiguration config = configuredWithChests();
        config.set("storm.expansions.interval-seconds", 11);
        config.set("storm.expansions.transition-seconds", 12);

        assertTrue(ConfigurationCheck.validate(config).stream()
                .anyMatch(error -> error.contains("Expansion count")));
    }

    @Test
    void validatorComparesFinalDiameterWithTheActualLastPhase() throws Exception {
        YamlConfiguration config = configuredWithChests();
        List<Map<String, Object>> phases = new ArrayList<>();
        double[] diameters = {240, 160, 96, 48, 8};
        for (double diameter : diameters) {
            Map<String, Object> phase = new LinkedHashMap<>();
            phase.put("wait", 10);
            phase.put("diameter", diameter);
            phase.put("duration", 10);
            phase.put("damage-hearts-per-second", 1.0);
            phases.add(phase);
        }
        config.set("storm.phases", phases);
        config.set("storm.final.diameter", 9);

        assertTrue(ConfigurationCheck.validate(config).stream()
                .anyMatch(error -> error.contains("Final storm diameter")));
    }

    @Test
    void validatorRejectsUnsafeTestModeTimings() throws Exception {
        YamlConfiguration config = configuredWithChests();
        config.set("test-mode.queue-countdown-seconds", 4);
        config.set("test-mode.phase-timing-scale", 0.01);

        List<String> errors = ConfigurationCheck.validate(config);
        assertTrue(errors.stream().anyMatch(error -> error.contains("test-mode.queue-countdown-seconds")));
        assertTrue(errors.stream().anyMatch(error -> error.contains("test-mode.phase-timing-scale")));
    }

    @Test
    void validatorDefaultsMissingTestModeSettingsForExistingConfigs() throws Exception {
        YamlConfiguration config = configuredWithChests();
        config.set("test-mode", null);

        assertTrue(ConfigurationCheck.validate(config).stream()
                .noneMatch(error -> error.startsWith("test-mode.")));
    }

    private YamlConfiguration configuredWithChests() throws Exception {
        try (InputStream stream = getClass().getResourceAsStream("/config.yml")) {
            assertNotNull(stream);
            YamlConfiguration config = new YamlConfiguration();
            config.loadFromString(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            List<Map<String, Object>> chests = new ArrayList<>();
            for (int x = 10; x < 18; x++) {
                Map<String, Object> chest = new LinkedHashMap<>();
                chest.put("x", x);
                chest.put("y", 64);
                chest.put("z", 0);
                chests.add(chest);
            }
            config.set("arena.loot-chests", chests);
            return config;
        }
    }
}
