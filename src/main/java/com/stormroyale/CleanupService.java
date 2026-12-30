package com.stormroyale;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.function.Consumer;

final class CleanupService {
    record Key(UUID world, int x, int y, int z) {}
    private final StormRoyalePlugin plugin;
    private final LinkedHashSet<Key> tracked = new LinkedHashSet<>();
    private final Map<Key, BlockData> waterOrigins = new HashMap<>();
    private final Map<Key, BlockData> pendingWaterOrigins = new LinkedHashMap<>();
    private final ArrayDeque<Key> pending = new ArrayDeque<>();
    private final List<Consumer<Boolean>> completionCallbacks = new ArrayList<>();
    private BukkitTask cleanupTask;
    private BukkitTask waterTrackingTask;

    CleanupService(StormRoyalePlugin plugin) { this.plugin = plugin; }

    void track(Block block) {
        if (block != null && block.getWorld().equals(plugin.arena().runtime())) tracked.add(key(block));
    }

    void onPlace(BlockPlaceEvent event) {
        Material type = event.getBlockPlaced().getType();
        if (type == Material.COBWEB || type == Material.WATER || type.name().endsWith("_PLANKS"))
            track(event.getBlockPlaced());
    }

    void onBreak(BlockBreakEvent event) {
        Key key = key(event.getBlock());
        tracked.remove(key);
        waterOrigins.remove(key);
    }

    void onPhysics(Block block) {
        if (!tracked.contains(key(block))) return;
        Material type = block.getType();
        if (type != Material.COBWEB && type != Material.WATER && !type.name().endsWith("_PLANKS")) {
            Key key = key(block);
            tracked.remove(key);
            waterOrigins.remove(key);
        }
    }

    void onBucket(PlayerBucketEmptyEvent event) {
        if (event.getBucket() != Material.WATER_BUCKET) return;
        Block target = event.getBlockClicked().getRelative(event.getBlockFace());
        if (!target.isPassable()) return;
        Key source = key(target);
        BlockData original = target.getBlockData().clone();
        tracked.add(source);
        waterOrigins.putIfAbsent(source, original);
        queueWaterTracking(target);
    }

    void onFlow(BlockFromToEvent event) {
        Key source = key(event.getBlock());
        if (!tracked.contains(source) || !event.getToBlock().isPassable()
                || event.getToBlock().getType() == Material.WATER) return;
        queueWaterTracking(event.getToBlock());
    }

    private void queueWaterTracking(Block block) {
        Key location = key(block);
        pendingWaterOrigins.putIfAbsent(location, block.getBlockData().clone());
        if (waterTrackingTask != null && !waterTrackingTask.isCancelled()) return;
        waterTrackingTask = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int processed = 0;
            Iterator<Map.Entry<Key, BlockData>> iterator = pendingWaterOrigins.entrySet().iterator();
            while (iterator.hasNext() && processed++ < 128) {
                Map.Entry<Key, BlockData> entry = iterator.next();
                Key pendingKey = entry.getKey();
                iterator.remove();
                var world = Bukkit.getWorld(pendingKey.world());
                if (world == null || !world.equals(plugin.arena().runtime())
                        || !world.isChunkLoaded(pendingKey.x() >> 4, pendingKey.z() >> 4)) continue;
                if (world.getBlockAt(pendingKey.x(), pendingKey.y(), pendingKey.z()).getType() == Material.WATER) {
                    tracked.add(pendingKey);
                    waterOrigins.putIfAbsent(pendingKey, entry.getValue());
                }
            }
            if (pendingWaterOrigins.isEmpty()) {
                waterTrackingTask.cancel();
                waterTrackingTask = null;
            }
        }, 1L, 1L);
    }

    void trackWeavingRegion(org.bukkit.Location center, Map<Key, Material> before) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!plugin.isActiveGameplay()) return;
            before.forEach((key, prior) -> {
                var world = Bukkit.getWorld(key.world());
                if (world == null || prior != Material.AIR || !world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) return;
                if (world.getBlockAt(key.x(), key.y(), key.z()).getType() == Material.COBWEB) tracked.add(key);
            });
        });
    }

    Map<Key, Material> snapshotWebArea(org.bukkit.Location location) {
        Map<Key, Material> result = new HashMap<>();
        var world = location.getWorld();
        if (world == null) return result;
        int cx = location.getBlockX(), cy = location.getBlockY(), cz = location.getBlockZ();
        for (int x = cx - 1; x <= cx + 1; x++)
            for (int y = cy - 1; y <= cy + 1; y++)
                for (int z = cz - 1; z <= cz + 1; z++)
                    if (world.isChunkLoaded(x >> 4, z >> 4)) result.put(new Key(world.getUID(), x, y, z), world.getBlockAt(x, y, z).getType());
        return result;
    }

    void beginCleanup(Consumer<Boolean> completion) {
        completionCallbacks.add(completion);
        if (cleanupTask != null && !cleanupTask.isCancelled()) return;
        pending.clear();
        pending.addAll(tracked);
        if (pending.isEmpty()) {
            completeCleanup();
            return;
        }
        int batch = plugin.getConfig().getInt("storm.cleanup.batch-size", 64);
        BukkitTask[] taskRef = new BukkitTask[1];
        taskRef[0] = Bukkit.getScheduler().runTaskTimer(plugin, (Runnable) () -> {
            if (!plugin.isActiveGameplay()) {
                taskRef[0].cancel();
                pending.clear();
                cleanupTask = null;
                completionCallbacks.clear();
                return;
            }
            int done = 0;
            while (done++ < batch && !pending.isEmpty()) {
                Key key = pending.removeFirst();
                var world = Bukkit.getWorld(key.world());
                if (world == null) { tracked.remove(key); waterOrigins.remove(key); continue; }
                if (!world.isChunkLoaded(key.x() >> 4, key.z() >> 4)) continue;
                boolean retry = false;
                try {
                    Block block = world.getBlockAt(key.x(), key.y(), key.z());
                    if (block.getType() == Material.COBWEB || block.getType().name().endsWith("_PLANKS")
                            || block.getType() == Material.WATER) {
                        if (block.getType() == Material.WATER && hasUntrackedAdjacentWater(block)) retry = true;
                        else if (block.getType() == Material.WATER)
                            block.setBlockData(waterOrigins.getOrDefault(key, Bukkit.createBlockData(Material.AIR)), false);
                        else block.setType(Material.AIR, false);
                    }
                } catch (RuntimeException ex) {
                    plugin.getLogger().warning("Failed cleaning temporary block at " + key.x() + "," + key.y() + "," + key.z() + ": " + ex.getMessage());
                    retry = true;
                }
                if (retry) tracked.add(key);
                else {
                    tracked.remove(key);
                    waterOrigins.remove(key);
                }
            }
            if (pending.isEmpty()) {
                taskRef[0].cancel();
                cleanupTask = null;
                completeCleanup();
            }
        }, 1L, 1L);
        cleanupTask = taskRef[0];
    }

    void clear() {
        tracked.clear();
        waterOrigins.clear();
        pendingWaterOrigins.clear();
        pending.clear();
        completionCallbacks.clear();
        if (cleanupTask != null) cleanupTask.cancel();
        cleanupTask = null;
        if (waterTrackingTask != null) waterTrackingTask.cancel();
        waterTrackingTask = null;
    }
    private void completeCleanup() {
        boolean complete = tracked.isEmpty();
        List<Consumer<Boolean>> callbacks = List.copyOf(completionCallbacks);
        completionCallbacks.clear();
        callbacks.forEach(callback -> callback.accept(complete));
    }
    void forget(Block block) {
        Key key = key(block);
        tracked.remove(key);
        waterOrigins.remove(key);
    }
    private boolean hasUntrackedAdjacentWater(Block block) {
        for (org.bukkit.block.BlockFace face : List.of(org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN,
                org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH,
                org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST)) {
            Block adjacent = block.getRelative(face);
            if (adjacent.getType() == Material.WATER && !tracked.contains(key(adjacent))) return true;
        }
        return false;
    }
    private Key key(Block b) { return new Key(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ()); }
}
