package com.stormroyale;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;
import java.util.UUID;

final class MatchVoteMenu {
    private static final int SHIELD_STUN_YES = 10;
    private static final int SHIELD_STUN_NO = 12;
    private static final int SHIELDS_YES = 14;
    private static final int SHIELDS_NO = 16;
    private static final int SUMMARY = 22;

    private static final class VoteHolder implements InventoryHolder {
        private final Inventory inventory;
        VoteHolder() { inventory = Bukkit.createInventory(this, 27, Component.text("ZoneWars Votes")); }
        @Override public Inventory getInventory() { return inventory; }
    }

    private final StormRoyalePlugin plugin;
    private final MatchVoting voting;

    MatchVoteMenu(StormRoyalePlugin plugin, MatchVoting voting) {
        this.plugin = plugin;
        this.voting = voting;
    }

    boolean isVoteMenu(Inventory inventory) {
        return inventory.getHolder(false) instanceof VoteHolder;
    }

    void open(Player player) {
        if (!plugin.canVote(player)) {
            player.sendMessage("Voting opens when the match countdown begins.");
            return;
        }
        VoteHolder holder = new VoteHolder();
        render(player, holder.inventory);
        player.openInventory(holder.inventory);
    }

    void openIfNeeded(Player player) {
        if (plugin.canVote(player) && !isVoteMenu(player.getOpenInventory().getTopInventory())) open(player);
    }

    void openQueued() {
        for (UUID playerId : plugin.queuedPlayerIds()) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && player.isOnline()) openIfNeeded(player);
        }
    }

    void handleClick(Player player, InventoryClickEvent event) {
        event.setCancelled(true);
        if (!plugin.canVote(player)) {
            player.sendMessage("Voting is closed or you are no longer queued.");
            closeFor(player);
            return;
        }
        if (event.getRawSlot() < 0 || event.getRawSlot() >= event.getView().getTopInventory().getSize()
                || event.getClick() != ClickType.LEFT && event.getClick() != ClickType.RIGHT)
            return;

        MatchVoting.Poll poll;
        boolean yes;
        switch (event.getRawSlot()) {
            case SHIELD_STUN_YES -> { poll = MatchVoting.Poll.SHIELD_STUN; yes = true; }
            case SHIELD_STUN_NO -> { poll = MatchVoting.Poll.SHIELD_STUN; yes = false; }
            case SHIELDS_YES -> { poll = MatchVoting.Poll.SHIELDS; yes = true; }
            case SHIELDS_NO -> { poll = MatchVoting.Poll.SHIELDS; yes = false; }
            default -> { return; }
        }

        UUID playerId = player.getUniqueId();
        if (voting.vote(playerId, poll, yes)) {
            player.sendMessage("Vote updated. It locks when the countdown ends or everyone votes.");
            plugin.voteUpdated();
        }
    }

    void handleDrag(InventoryDragEvent event) {
        event.setCancelled(true);
    }

    void closeFor(Player player) {
        if (isVoteMenu(player.getOpenInventory().getTopInventory())) player.closeInventory();
    }

    void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) closeFor(player);
    }

    void refresh() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (!isVoteMenu(top)) continue;
            if (!plugin.canVote(player)) closeFor(player);
            else render(player, top);
        }
    }

    private void render(Player player, Inventory inventory) {
        inventory.clear();
        List<UUID> queued = plugin.queuedPlayerIds();
        MatchVoting.Totals shields = voting.totals(MatchVoting.Poll.SHIELDS, queued);
        MatchVoting.Totals stuns = voting.totals(MatchVoting.Poll.SHIELD_STUN, queued);
        inventory.setItem(SHIELD_STUN_YES, option(Material.GREEN_WOOL, "Vanilla shield stun: ON",
                voting.voteOf(player.getUniqueId(), MatchVoting.Poll.SHIELD_STUN), true, stuns));
        inventory.setItem(SHIELD_STUN_NO, option(Material.RED_WOOL, "Vanilla shield stun: OFF",
                voting.voteOf(player.getUniqueId(), MatchVoting.Poll.SHIELD_STUN), false, stuns));
        inventory.setItem(SHIELDS_YES, option(Material.SHIELD, "Shields: ON",
                voting.voteOf(player.getUniqueId(), MatchVoting.Poll.SHIELDS), true, shields));
        inventory.setItem(SHIELDS_NO, option(Material.BARRIER, "Shields: OFF",
                voting.voteOf(player.getUniqueId(), MatchVoting.Poll.SHIELDS), false, shields));

        ItemStack summary = new ItemStack(Material.PAPER);
        ItemMeta meta = summary.getItemMeta();
        meta.displayName(Component.text("Your current votes"));
        meta.lore(List.of(
                Component.text("Shields: " + choice(voting.voteOf(player.getUniqueId(), MatchVoting.Poll.SHIELDS))),
                Component.text("Shield stun: " + choice(voting.voteOf(player.getUniqueId(), MatchVoting.Poll.SHIELD_STUN))),
                Component.text("Only queued players count. Vote in both polls to start early."),
                Component.text("Otherwise, voting ends when the queue countdown expires."),
                Component.text("Tie/default: no shields; vanilla shield stun.")));
        summary.setItemMeta(meta);
        inventory.setItem(SUMMARY, summary);
    }

    private ItemStack option(Material material, String name, Boolean selected, boolean yes, MatchVoting.Totals totals) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name));
        meta.lore(List.of(
                Component.text(Boolean.valueOf(yes).equals(selected) ? "Your current choice" : "Click to vote"),
                Component.text("Votes — ON: " + totals.yes() + ", OFF: " + totals.no())));
        item.setItemMeta(meta);
        return item;
    }

    private String choice(Boolean vote) {
        return vote == null ? "not voted" : vote ? "yes" : "no";
    }
}
