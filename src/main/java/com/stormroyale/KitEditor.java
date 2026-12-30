package com.stormroyale;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.*;

final class KitEditor {
    private static final class EditorHolder implements InventoryHolder {
        private final Inventory inventory;
        EditorHolder() { inventory = Bukkit.createInventory(this, 54, Component.text("Kit Layout")); }
        @Override public Inventory getInventory() { return inventory; }
    }

    private final StormRoyalePlugin plugin;
    private final KitService kit;
    private final PlayerLayouts layouts;

    KitEditor(StormRoyalePlugin plugin, KitService kit, PlayerLayouts layouts) {
        this.plugin = plugin;
        this.kit = kit;
        this.layouts = layouts;
    }

    boolean isEditor(Inventory inventory) { return inventory.getHolder(false) instanceof EditorHolder; }

    void open(Player player) {
        if (!empty(player.getItemOnCursor())) {
            player.sendMessage("Put the item on your cursor away before opening the kit editor.");
            return;
        }
        EditorHolder holder = new EditorHolder();
        List<ItemStack> canonical = kit.canonicalKit();
        int[] slots = layouts.get(player.getUniqueId(), canonical.size());
        for (int i = 0; i < canonical.size(); i++) holder.inventory.setItem(slots[i], canonical.get(i).clone());
        holder.inventory.setItem(49, button(Material.LIME_DYE, "Save layout"));
        holder.inventory.setItem(51, button(Material.RED_DYE, "Reset layout"));
        holder.inventory.setItem(53, button(Material.BARRIER, "Close"));
        player.openInventory(holder.inventory);
    }

    void click(Player player, Inventory inventory, int rawSlot) {
        if (!(inventory.getHolder(false) instanceof EditorHolder)) return;
        if (rawSlot == 49) {
            try {
                int[] slots = slotsByIdentity(player, inventory);
                layouts.save(player.getUniqueId(), slots);
                player.sendMessage("Kit layout saved.");
                player.closeInventory();
            } catch (IOException | IllegalArgumentException ex) {
                player.sendMessage("Unable to save that layout: " + ex.getMessage());
            }
            return;
        }
        if (rawSlot == 51) {
            for (int i = 0; i < inventory.getSize(); i++) inventory.setItem(i, null);
            List<ItemStack> items = kit.canonicalKit();
            for (int i = 0; i < items.size(); i++) inventory.setItem(i, items.get(i).clone());
            inventory.setItem(49, button(Material.LIME_DYE, "Save layout"));
            inventory.setItem(51, button(Material.RED_DYE, "Reset layout"));
            inventory.setItem(53, button(Material.BARRIER, "Close"));
            player.setItemOnCursor(null);
            return;
        }
        if (rawSlot == 53) {
            player.setItemOnCursor(null);
            player.closeInventory();
            return;
        }
        if (rawSlot < 0 || rawSlot >= 36) return;
        ItemStack cursor = player.getItemOnCursor();
        ItemStack target = inventory.getItem(rawSlot);
        if (!empty(cursor) && !kit.isCanonical(cursor)) return;
        if (!empty(target) && !kit.isCanonical(target)) return;
        if (!empty(cursor) && !exactCanonical(cursor)) return;
        if (!empty(target) && !exactCanonical(target)) return;
        inventory.setItem(rawSlot, empty(cursor) ? null : cursor.clone());
        player.setItemOnCursor(empty(target) ? null : target.clone());
    }

    void close(Player player, Inventory inventory) {
        if (isEditor(inventory)) player.setItemOnCursor(null);
    }

    private int[] slotsByIdentity(Player player, Inventory inventory) {
        List<ItemStack> canonical = kit.canonicalKit();
        if (!empty(player.getItemOnCursor()))
            throw new IllegalArgumentException("Put the selected kit item back before saving");
        int[] slots = new int[canonical.size()];
        Arrays.fill(slots, -1);
        for (int slot = 0; slot < 36; slot++) {
            ItemStack item = inventory.getItem(slot);
            if (empty(item)) continue;
            if (!exactCanonical(item)) throw new IllegalArgumentException("Only untouched canonical kit stacks can be saved");
            String id = item.getItemMeta().getPersistentDataContainer().get(kit.identityKey(), PersistentDataType.STRING);
            int index = -1;
            for (int i = 0; i < canonical.size(); i++)
                if (id.equals(canonical.get(i).getItemMeta().getPersistentDataContainer().get(kit.identityKey(), PersistentDataType.STRING))) index = i;
            if (index < 0 || slots[index] != -1) throw new IllegalArgumentException("Missing or duplicated kit item");
            slots[index] = slot;
        }
        if (Arrays.stream(slots).anyMatch(slot -> slot < 0)) throw new IllegalArgumentException("Every canonical kit item must remain in the editor");
        return slots;
    }

    private boolean exactCanonical(ItemStack item) {
        if (!kit.isCanonical(item)) return false;
        return kit.canonicalKit().stream().anyMatch(expected -> expected.isSimilar(item) && expected.getAmount() == item.getAmount());
    }

    private boolean empty(ItemStack item) { return item == null || item.getType().isAir(); }

    private ItemStack button(Material type, String name) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name));
        item.setItemMeta(meta);
        return item;
    }
}
