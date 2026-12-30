package com.stormroyale;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

final class PlayerLayouts {
    private final JavaPlugin plugin;
    private final File file;
    private final Map<UUID, int[]> layouts = new HashMap<>();

    PlayerLayouts(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "kit-layouts.yml");
        load();
    }

    int[] get(UUID id, int itemCount) {
        int[] saved = layouts.get(id);
        if (saved == null || !LayoutRules.isValid(saved, itemCount)) return defaultSlots(itemCount);
        return saved.clone();
    }

    void save(UUID id, int[] slots) throws IOException {
        if (!LayoutRules.isValid(slots, slots == null ? 0 : slots.length)) throw new IllegalArgumentException("Invalid kit layout");
        Map<UUID, int[]> staged = new HashMap<>(layouts);
        staged.put(id, slots.clone());
        YamlConfiguration yaml = new YamlConfiguration();
        for (var entry : staged.entrySet()) yaml.set("layouts." + entry.getKey().toString(), Arrays.stream(entry.getValue()).boxed().toList());
        File parent = file.getParentFile();
        if (!parent.exists() && !parent.mkdirs()) throw new IOException("Unable to create plugin data folder");
        File temp = new File(parent, file.getName() + ".tmp");
        yaml.save(temp);
        try {
            java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        layouts.clear();
        layouts.putAll(staged);
    }

    private void load() {
        if (!file.isFile()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        var section = yaml.getConfigurationSection("layouts");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                List<Integer> values = yaml.getIntegerList("layouts." + key);
                int[] slots = values.stream().mapToInt(Integer::intValue).toArray();
                if (slots.length > 0 && LayoutRules.isValid(slots, slots.length)) layouts.put(id, slots);
            } catch (IllegalArgumentException ex) {
                plugin.getLogger().warning("Ignoring invalid kit layout for UUID " + key);
            }
        }
    }

    private int[] defaultSlots(int count) {
        int[] slots = new int[count];
        for (int i = 0; i < count; i++) slots[i] = i;
        return slots;
    }
}
