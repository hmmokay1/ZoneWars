package com.stormroyale;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionType;

import java.util.*;

final class KitService {
    private final StormRoyalePlugin plugin;
    private final NamespacedKey kitItem;

    KitService(StormRoyalePlugin plugin) {
        this.plugin = plugin;
        this.kitItem = new NamespacedKey(plugin, "kit_item");
    }

    NamespacedKey identityKey() { return kitItem; }

    List<ItemStack> canonicalKit() {
        List<ItemStack> items = new ArrayList<>();
        items.add(weapon(Material.NETHERITE_SWORD, Map.of(Enchantment.SHARPNESS, 5, Enchantment.FIRE_ASPECT, 2,
                Enchantment.SWEEPING_EDGE, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1), "sword"));
        items.add(weapon(Material.NETHERITE_AXE, Map.of(Enchantment.SHARPNESS, 5, Enchantment.EFFICIENCY, 5,
                Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1), "axe"));
        items.add(tag(new ItemStack(Material.COBWEB, 64), "webs"));
        items.add(tag(new ItemStack(materialFromConfig(), KitRules.WOOD_AMOUNT), "wood"));
        items.add(tag(new ItemStack(Material.WATER_BUCKET), "water_a"));
        items.add(tag(new ItemStack(Material.WATER_BUCKET), "water_b"));
        items.add(tag(new ItemStack(Material.GOLDEN_APPLE, 64), "golden_apples_a"));
        items.add(weapon(Material.DIAMOND_PICKAXE, Map.of(Enchantment.EFFICIENCY, 5, Enchantment.UNBREAKING, 3,
                Enchantment.MENDING, 1, Enchantment.SILK_TOUCH, 1), "pickaxe"));
        items.add(tag(new ItemStack(Material.GOLDEN_APPLE, 64), "golden_apples_b"));
        items.add(tag(new ItemStack(Material.EXPERIENCE_BOTTLE, KitRules.XP_BOTTLES_AMOUNT), "xp"));
        addPotions(items, Material.SPLASH_POTION, PotionType.SWIFTNESS, KitRules.SPEED_POTIONS, "speed");
        addPotions(items, Material.SPLASH_POTION, PotionType.STRONG_STRENGTH, KitRules.STRENGTH_POTIONS, "strength");
        addPotions(items, Material.SPLASH_POTION, PotionType.FIRE_RESISTANCE, KitRules.FIRE_RESISTANCE_POTIONS, "fire_resistance");
        addPotions(items, Material.SPLASH_POTION, PotionType.STRONG_HEALING, KitRules.HEALING_POTIONS, "healing");
        addPotions(items, Material.SPLASH_POTION, PotionType.WEAVING, KitRules.WEAVING_POTIONS, "weaving");
        return List.copyOf(items);
    }

    void giveKit(org.bukkit.entity.Player player, PlayerLayouts layouts) {
        List<ItemStack> kit = canonicalKit();
        int[] slots = layouts.get(player.getUniqueId(), kit.size());
        for (int i = 0; i < kit.size(); i++) player.getInventory().setItem(slots[i], kit.get(i).clone());
        var armor = player.getInventory().getArmorContents();
        armor[3] = enchanted(Material.DIAMOND_HELMET, Map.of(Enchantment.PROTECTION, 4,
                Enchantment.RESPIRATION, 3, Enchantment.AQUA_AFFINITY, 1, Enchantment.UNBREAKING, 3,
                Enchantment.MENDING, 1), "helmet");
        armor[2] = enchanted(Material.DIAMOND_CHESTPLATE, Map.of(Enchantment.PROTECTION, 4,
                Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1), "chestplate");
        armor[1] = enchanted(Material.DIAMOND_LEGGINGS, Map.of(Enchantment.PROTECTION, 4,
                Enchantment.SWIFT_SNEAK, 3, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1), "leggings");
        armor[0] = enchanted(Material.DIAMOND_BOOTS, Map.of(Enchantment.PROTECTION, 4,
                Enchantment.FEATHER_FALLING, 4, Enchantment.DEPTH_STRIDER, 3, Enchantment.SOUL_SPEED, 3,
                Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1), "boots");
        player.getInventory().setArmorContents(armor);
    }

    boolean isCanonical(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return false;
        String id = stack.getItemMeta().getPersistentDataContainer().get(kitItem, PersistentDataType.STRING);
        if (id == null) return false;
        if ((id.equals("water_a") || id.equals("water_b"))
                && (stack.getType() == Material.WATER_BUCKET || stack.getType() == Material.BUCKET)
                && stack.getAmount() == 1) return true;
        for (ItemStack canonical : canonicalKit()) {
            if (!id.equals(canonical.getItemMeta().getPersistentDataContainer().get(kitItem, PersistentDataType.STRING))
                    || stack.getAmount() > canonical.getAmount()) continue;
            ItemStack normalized = stack.clone();
            ItemMeta normalizedMeta = normalized.getItemMeta();
            if (normalizedMeta instanceof Damageable damageable) {
                damageable.setDamage(0);
                normalized.setItemMeta(normalizedMeta);
            }
            if (canonical.isSimilar(normalized)) return true;
        }
        return false;
    }

    boolean isWaterIdentity(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return false;
        String id = stack.getItemMeta().getPersistentDataContainer().get(kitItem, PersistentDataType.STRING);
        return (id != null && (id.equals("water_a") || id.equals("water_b")))
                && (stack.getType() == Material.WATER_BUCKET || stack.getType() == Material.BUCKET);
    }

    void retagWaterContainers(org.bukkit.entity.Player player) {
        Set<String> present = new HashSet<>();
        for (ItemStack item : player.getInventory().getContents())
            if (isWaterIdentity(item))
                present.add(item.getItemMeta().getPersistentDataContainer().get(kitItem, PersistentDataType.STRING));
        if (isWaterIdentity(player.getInventory().getItemInOffHand()))
            present.add(player.getInventory().getItemInOffHand().getItemMeta().getPersistentDataContainer().get(kitItem, PersistentDataType.STRING));
        for (int slot = 0; slot < player.getInventory().getSize(); slot++) {
            ItemStack item = player.getInventory().getItem(slot);
            if (item == null || (item.getType() != Material.WATER_BUCKET && item.getType() != Material.BUCKET)) continue;
            if (isWaterIdentity(item)) continue;
            String id = !present.contains("water_a") ? "water_a" : !present.contains("water_b") ? "water_b" : null;
            if (id == null) continue;
            ItemMeta meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(kitItem, PersistentDataType.STRING, id);
            item.setItemMeta(meta);
            present.add(id);
        }
    }

    private Material materialFromConfig() {
        return KitRules.WOOD_MATERIAL;
    }

    private ItemStack weapon(Material type, Map<Enchantment, Integer> enchants, String id) {
        return enchanted(type, enchants, id);
    }

    private ItemStack enchanted(Material type, Map<Enchantment, Integer> enchants, String id) {
        ItemStack item = new ItemStack(type);
        enchants.forEach(item::addUnsafeEnchantment);
        return tag(item, id);
    }

    private void addPotions(List<ItemStack> items, Material material, PotionType type, int count, String id) {
        for (int i = 1; i <= count; i++) items.add(potion(material, type, id + "_" + i));
    }

    private ItemStack potion(Material material, PotionType type, String id) {
        ItemStack item = new ItemStack(material);
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setBasePotionType(type);
        item.setItemMeta(meta);
        return tag(item, id);
    }

    private ItemStack tag(ItemStack item, String id) {
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(kitItem, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        return item;
    }
}
