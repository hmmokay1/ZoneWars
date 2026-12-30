package com.stormroyale;

import org.bukkit.GameMode;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.*;

final class PlayerStateStore {
    private record State(ItemStack[] storage, ItemStack[] armor, ItemStack offhand, ItemStack cursor,
                         int heldSlot, int level, int totalExperience, float experience, int food, float saturation,
                         double health, int fireTicks, GameMode gameMode, List<PotionEffect> effects) {}

    private final JavaPlugin plugin;
    private final File file;
    private final Map<UUID, State> saved = new HashMap<>();

    PlayerStateStore(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "player-states.yml");
        load();
    }

    void capture(Collection<Player> players) throws IOException {
        Map<UUID, State> staged = new HashMap<>(saved);
        for (Player player : players) staged.put(player.getUniqueId(), capture(player));
        write(staged);
        saved.clear();
        saved.putAll(staged);
    }

    boolean contains(UUID id) { return saved.containsKey(id); }

    boolean restore(Player player) {
        UUID id = player.getUniqueId();
        State state = saved.get(id);
        if (state == null) return false;
        try {
            player.closeInventory();
            player.getInventory().setStorageContents(cloneItems(state.storage()));
            player.getInventory().setArmorContents(cloneItems(state.armor()));
            player.getInventory().setItemInOffHand(cloneItem(state.offhand()));
            player.getInventory().setHeldItemSlot(state.heldSlot());
            player.setItemOnCursor(cloneItem(state.cursor()));
            player.setGameMode(state.gameMode());
            player.setTotalExperience(state.totalExperience());
            player.setLevel(state.level());
            player.setExp(state.experience());
            player.setFoodLevel(state.food());
            player.setSaturation(state.saturation());
            double maxHealth = Objects.requireNonNull(player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH)).getValue();
            player.setHealth(Math.max(0.1, Math.min(maxHealth, state.health())));
            player.setFireTicks(state.fireTicks());
            for (PotionEffect effect : player.getActivePotionEffects()) player.removePotionEffect(effect.getType());
            state.effects().forEach(player::addPotionEffect);

            Map<UUID, State> staged = new HashMap<>(saved);
            staged.remove(id);
            write(staged);
            saved.clear();
            saved.putAll(staged);
            return true;
        } catch (IOException | RuntimeException ex) {
            plugin.getLogger().severe("Could not complete restoration of saved player state for " + id + ": " + ex.getMessage());
            ex.printStackTrace();
            return true;
        }
    }

    private State capture(Player player) {
        return new State(cloneItems(player.getInventory().getStorageContents()),
                cloneItems(player.getInventory().getArmorContents()),
                cloneItem(player.getInventory().getItemInOffHand()), cloneItem(player.getItemOnCursor()),
                player.getInventory().getHeldItemSlot(), player.getLevel(), player.getTotalExperience(), player.getExp(), player.getFoodLevel(),
                player.getSaturation(), player.getHealth(), player.getFireTicks(), player.getGameMode(),
                List.copyOf(player.getActivePotionEffects()));
    }

    private void load() {
        if (!file.isFile()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        var players = yaml.getConfigurationSection("players");
        if (players == null) return;
        for (String key : players.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                String root = "players." + key;
                List<?> storageRaw = yaml.getList(root + ".storage");
                List<?> armorRaw = yaml.getList(root + ".armor");
                List<?> effectRaw = yaml.getList(root + ".effects");
                if (storageRaw == null || storageRaw.size() != 36 || armorRaw == null || armorRaw.size() != 4 || effectRaw == null)
                    throw new IllegalArgumentException("saved inventory has an invalid shape");
                ItemStack[] storage = items(storageRaw);
                ItemStack[] armor = items(armorRaw);
                ItemStack offhand = yaml.getItemStack(root + ".offhand");
                ItemStack cursor = yaml.getItemStack(root + ".cursor");
                List<PotionEffect> effects = new ArrayList<>();
                for (Object effect : effectRaw) {
                    if (!(effect instanceof PotionEffect potionEffect))
                        throw new IllegalArgumentException("saved potion effect is invalid");
                    effects.add(potionEffect);
                }
                GameMode gameMode = GameMode.valueOf(yaml.getString(root + ".game-mode", "SURVIVAL"));
                int heldSlot = yaml.getInt(root + ".held-slot");
                if (heldSlot < 0 || heldSlot > 8) throw new IllegalArgumentException("saved hotbar slot is invalid");
                saved.put(id, new State(storage, armor, offhand, cursor, heldSlot, yaml.getInt(root + ".level"),
                        yaml.getInt(root + ".total-experience"), (float) yaml.getDouble(root + ".experience"),
                        yaml.getInt(root + ".food"), (float) yaml.getDouble(root + ".saturation"),
                        yaml.getDouble(root + ".health"), yaml.getInt(root + ".fire-ticks"), gameMode, List.copyOf(effects)));
            } catch (RuntimeException ex) {
                plugin.getLogger().severe("Ignoring invalid saved player state for UUID " + key + ": " + ex.getMessage());
            }
        }
    }

    private ItemStack[] items(List<?> raw) {
        ItemStack[] result = new ItemStack[raw.size()];
        for (int i = 0; i < raw.size(); i++) {
            Object item = raw.get(i);
            if (item != null && !(item instanceof ItemStack)) throw new IllegalArgumentException("saved item is invalid");
            result[i] = item instanceof ItemStack stack ? stack.clone() : null;
        }
        return result;
    }

    private ItemStack[] cloneItems(ItemStack[] source) {
        ItemStack[] result = new ItemStack[source.length];
        for (int i = 0; i < source.length; i++) result[i] = cloneItem(source[i]);
        return result;
    }

    private ItemStack cloneItem(ItemStack item) { return item == null ? null : item.clone(); }

    private void write(Map<UUID, State> values) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        for (var entry : values.entrySet()) {
            String root = "players." + entry.getKey();
            State state = entry.getValue();
            yaml.set(root + ".storage", Arrays.asList(cloneItems(state.storage())));
            yaml.set(root + ".armor", Arrays.asList(cloneItems(state.armor())));
            yaml.set(root + ".offhand", cloneItem(state.offhand()));
            yaml.set(root + ".cursor", cloneItem(state.cursor()));
            yaml.set(root + ".held-slot", state.heldSlot());
            yaml.set(root + ".level", state.level());
            yaml.set(root + ".total-experience", state.totalExperience());
            yaml.set(root + ".experience", state.experience());
            yaml.set(root + ".food", state.food());
            yaml.set(root + ".saturation", state.saturation());
            yaml.set(root + ".health", state.health());
            yaml.set(root + ".fire-ticks", state.fireTicks());
            yaml.set(root + ".game-mode", state.gameMode().name());
            yaml.set(root + ".effects", state.effects());
        }
        File parent = file.getParentFile();
        if (!parent.exists() && !parent.mkdirs()) throw new IOException("Unable to create plugin data folder");
        File temp = new File(parent, file.getName() + ".tmp");
        yaml.save(temp);
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
