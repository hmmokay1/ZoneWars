package com.stormroyale;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class LootService {
    private record Pos(UUID world, int x, int y, int z) {}
    private static final class LootHolder implements InventoryHolder {
        private final Inventory inventory;
        private final Pos pos;
        LootHolder(Pos pos) {
            this.pos = pos;
            this.inventory = Bukkit.createInventory(this, 9, Component.text("Storm Loot"));
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    private record Bonus(String key, PotionType potion, Material material, int weight) {}
    private final StormRoyalePlugin plugin;
    private final NamespacedKey lootKey;
    private final Map<Pos, List<ItemStack>> contents = new HashMap<>();
    private final Map<UUID, Integer> acquired = new HashMap<>();
    private final Map<UUID, Set<String>> effects = new HashMap<>();
    private final List<Bonus> bonuses = List.of(
            new Bonus("strength", PotionType.STRONG_STRENGTH, Material.SPLASH_POTION, 30),
            new Bonus("speed", PotionType.SWIFTNESS, Material.SPLASH_POTION, 30),
            new Bonus("health", PotionType.STRONG_HEALING, Material.SPLASH_POTION, 25),
            new Bonus("weaving", PotionType.WEAVING, Material.SPLASH_POTION, 15),
            new Bonus("oak_log", null, Material.OAK_LOG, 15));

    LootService(StormRoyalePlugin plugin) {
        this.plugin = plugin;
        this.lootKey = new NamespacedKey(plugin, "loot_item");
    }

    boolean generate(long matchId) {
        contents.clear(); acquired.clear(); effects.clear();
        List<Map<?, ?>> configuredChests = plugin.getConfig().getMapList("arena.loot-chests");
        if (configuredChests.size() < 8 || configuredChests.size() > 12) {
            plugin.getLogger().severe("Configure 8-12 unique accessible arena.loot-chests positions before starting a match.");
            return false;
        }
        Set<Pos> seen = new HashSet<>();
        var world = plugin.arena().runtime();
        if (world == null) return false;
        Random random = ThreadLocalRandom.current();
        for (Map<?, ?> raw : configuredChests) {
            try {
                int x = number(raw.get("x")), y = number(raw.get("y")), z = number(raw.get("z"));
                if (x < plugin.getConfig().getInt("arena.bounds.min.x") || x > plugin.getConfig().getInt("arena.bounds.max.x")
                        || y < plugin.getConfig().getInt("arena.bounds.min.y") || y > plugin.getConfig().getInt("arena.bounds.max.y")
                        || z < plugin.getConfig().getInt("arena.bounds.min.z") || z > plugin.getConfig().getInt("arena.bounds.max.z"))
                    throw new IllegalArgumentException("chest position is outside arena bounds");
                double centerX = plugin.getConfig().getDouble("arena.border.center-x");
                double centerZ = plugin.getConfig().getDouble("arena.border.center-z");
                double safeHalf = plugin.getConfig().getDouble("arena.border.diameter") / 2.0 - 1.0;
                if (Math.abs(x + 0.5 - centerX) > safeHalf || Math.abs(z + 0.5 - centerZ) > safeHalf)
                    throw new IllegalArgumentException("chest is outside the initial WorldBorder");
                if (y < world.getMinHeight() || y >= world.getMaxHeight() - 1)
                    throw new IllegalArgumentException("chest is outside the accessible world height");
                world.getChunkAt(x >> 4, z >> 4);
                if (!(world.getBlockAt(x, y, z).getState() instanceof Chest chest))
                    throw new IllegalArgumentException("position is not a chest at " + x + "," + y + "," + z);
                Pos pos = new Pos(world.getUID(), x, y, z);
                if (!seen.add(pos)) throw new IllegalArgumentException("duplicate chest position");
                if (chest.getBlockInventory().getSize() != 27)
                    throw new IllegalArgumentException("double chests are not supported; use single chests");
                if (!chest.getBlock().getRelative(org.bukkit.block.BlockFace.UP).isPassable()
                        || List.of(org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH,
                                org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST).stream()
                                .noneMatch(face -> chest.getBlock().getRelative(face).isPassable()))
                    throw new IllegalArgumentException("chest is obstructed and not accessible");
                List<ItemStack> generated = new ArrayList<>();
                int count = 1 + random.nextInt(2);
                for (int i = 0; i < count; i++) {
                    Bonus bonus = choose(random);
                    if (bonus == null || (!plugin.getConfig().getBoolean("loot.allow-duplicate-effects", false)
                            && generated.stream().anyMatch(item -> bonus.key().equals(item.getItemMeta().getPersistentDataContainer().get(lootKey, PersistentDataType.STRING))))) continue;
                    int configured = plugin.getConfig().getInt("loot.potions." + bonus.key().toUpperCase(Locale.ROOT), bonus.weight());
                    if (configured <= 0) continue;
                    generated.add(create(bonus, random));
                }
                contents.put(pos, generated);
            } catch (RuntimeException ex) {
                plugin.getLogger().severe("Invalid loot chest configuration: " + ex.getMessage());
                contents.clear();
                return false;
            }
        }
        return true;
    }

    boolean isChest(Block block) {
        if (block.getType() != Material.CHEST && block.getType() != Material.TRAPPED_CHEST) return false;
        var world = plugin.arena().runtime();
        if (world == null) return false;
        Pos target = pos(block.getLocation());
        for (Map<?, ?> raw : plugin.getConfig().getMapList("arena.loot-chests")) {
            try {
                if (target.x() == number(raw.get("x")) && target.y() == number(raw.get("y"))
                        && target.z() == number(raw.get("z"))
                        && target.world().equals(world.getUID())) return true;
            } catch (RuntimeException ignored) {
                return false;
            }
        }
        return false;
    }
    boolean owns(Inventory inventory) { return inventory.getHolder(false) instanceof LootHolder; }
    boolean open(Player player, Block block) {
        Pos pos = pos(block.getLocation());
        List<ItemStack> loot = contents.get(pos);
        if (loot == null || !plugin.isActive(player.getUniqueId())) return false;
        LootHolder holder = new LootHolder(pos);
        for (int i = 0; i < Math.min(9, loot.size()); i++) holder.inventory.setItem(i, loot.get(i).clone());
        player.openInventory(holder.inventory);
        return true;
    }

    void click(Player player, Inventory inventory, int rawSlot, boolean permittedClick) {
        if (!(inventory.getHolder(false) instanceof LootHolder holder) || rawSlot < 0 || rawSlot >= 9) return;
        if (!permittedClick || !plugin.isActive(player.getUniqueId()) || !plugin.isActiveGameplay()) return;
        int count = acquired.getOrDefault(player.getUniqueId(), 0);
        if (count >= plugin.getConfig().getInt("loot.per-player-limit", 3)) {
            player.sendMessage("You have reached the match loot limit.");
            return;
        }
        ItemStack item = inventory.getItem(rawSlot);
        if (item == null || item.getType().isAir() || !isLoot(item)) return;
        String identity = item.getItemMeta().getPersistentDataContainer().get(lootKey, PersistentDataType.STRING);
        if (identity == null) return;
        List<ItemStack> stored = contents.get(holder.pos);
        if (stored == null || rawSlot >= stored.size() || stored.get(rawSlot) == null
                || !identity.equals(stored.get(rawSlot).getItemMeta().getPersistentDataContainer()
                .get(lootKey, PersistentDataType.STRING))
                || item.getAmount() != stored.get(rawSlot).getAmount()
                || !item.isSimilar(stored.get(rawSlot))) {
            inventory.setItem(rawSlot, null);
            return;
        }
        Set<String> playerEffects = effects.computeIfAbsent(player.getUniqueId(), ignored -> new HashSet<>());
        if (!"oak_log".equals(identity)
                && !plugin.getConfig().getBoolean("loot.allow-duplicate-effects", false)
                && playerEffects.contains(identity)) {
            player.sendMessage("You already acquired that potion effect this match.");
            return;
        }
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(item.clone());
        if (!leftovers.isEmpty()) return;
        inventory.setItem(rawSlot, null);
        acquired.put(player.getUniqueId(), count + 1);
        if (!"oak_log".equals(identity)) playerEffects.add(identity);
        stored.set(rawSlot, null);
    }

    boolean isLoot(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        String identity = item.getItemMeta().getPersistentDataContainer().get(lootKey, PersistentDataType.STRING);
        if ("oak_log".equals(identity))
            return item.getType() == Material.OAK_LOG
                    && item.getAmount() >= LootRules.OAK_LOG_MIN
                    && item.getAmount() <= LootRules.OAK_LOG_MAX;
        if (!(item.getItemMeta() instanceof PotionMeta meta)) return false;
        return bonuses.stream().anyMatch(bonus -> bonus.key().equals(identity)
                && bonus.material() == item.getType() && bonus.potion() == meta.getBasePotionType());
    }

    void clear() { contents.clear(); acquired.clear(); effects.clear(); }

    private Bonus choose(Random random) {
        List<Bonus> enabled = bonuses.stream()
                .filter(b -> plugin.getConfig().getInt("loot.potions." + b.key().toUpperCase(Locale.ROOT), b.weight()) > 0)
                .toList();
        int total = enabled.stream().mapToInt(b -> plugin.getConfig().getInt("loot.potions." + b.key().toUpperCase(Locale.ROOT), b.weight())).sum();
        if (total <= 0) return null;
        int pick = random.nextInt(total);
        for (Bonus bonus : enabled) {
            pick -= plugin.getConfig().getInt("loot.potions." + bonus.key().toUpperCase(Locale.ROOT), bonus.weight());
            if (pick < 0) return bonus;
        }
        return null;
    }

    private ItemStack create(Bonus bonus, Random random) {
        if (bonus.material() == Material.OAK_LOG) {
            int amount = LootRules.OAK_LOG_MIN
                    + random.nextInt(LootRules.OAK_LOG_MAX - LootRules.OAK_LOG_MIN + 1);
            ItemStack logs = new ItemStack(Material.OAK_LOG, amount);
            ItemMeta meta = logs.getItemMeta();
            meta.getPersistentDataContainer().set(lootKey, PersistentDataType.STRING, bonus.key());
            logs.setItemMeta(meta);
            return logs;
        }
        ItemStack item = new ItemStack(bonus.material());
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setBasePotionType(bonus.potion());
        meta.getPersistentDataContainer().set(lootKey, PersistentDataType.STRING, bonus.key());
        item.setItemMeta(meta);
        return item;
    }

    private Pos pos(Location location) {
        return new Pos(location.getWorld().getUID(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    private int number(Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException("coordinate is not numeric");
        return n.intValue();
    }
}
