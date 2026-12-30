package com.stormroyale;

import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Entity;
import org.bukkit.Chunk;
import org.bukkit.entity.Item;
import org.bukkit.WorldCreator;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.Consumer;

final class ArenaService {
    private final StormRoyalePlugin plugin;
    private boolean resetting;

    ArenaService(StormRoyalePlugin plugin) { this.plugin = plugin; }

    World lobby() { return Bukkit.getWorld(plugin.getConfig().getString("worlds.lobby", "lobby")); }
    World runtime() { return Bukkit.getWorld(plugin.getConfig().getString("worlds.runtime", "storm_arena")); }
    World ensureLobbyLoaded() {
        World world = lobby();
        return world != null ? world : Bukkit.createWorld(new WorldCreator(plugin.getConfig().getString("worlds.lobby", "lobby")));
    }
    World ensureRuntimeLoaded() {
        World world = runtime();
        return world != null ? world : Bukkit.createWorld(new WorldCreator(plugin.getConfig().getString("worlds.runtime", "storm_arena")));
    }

    boolean hasPendingReset() {
        return new java.io.File(plugin.getDataFolder(), "arena-reset.pending").isFile();
    }

    boolean pendingResetMatchesConfiguration() throws IOException {
        Path marker = plugin.getDataFolder().toPath().resolve("arena-reset.pending");
        if (!Files.isRegularFile(marker)) return true;
        Map<String, String> values = new HashMap<>();
        for (String line : Files.readAllLines(marker)) {
            int separator = line.indexOf('=');
            if (separator > 0) values.put(line.substring(0, separator), line.substring(separator + 1));
        }
        return plugin.getConfig().getString("worlds.runtime", "storm_arena").equals(values.get("runtime"))
                && plugin.getConfig().getString("worlds.template", "storm_template").equals(values.get("template"));
    }

    void markDirty() throws IOException {
        Path data = plugin.getDataFolder().toPath();
        Files.createDirectories(data);
        Path marker = data.resolve("arena-reset.pending");
        Path temp = data.resolve("arena-reset.pending.tmp");
        Files.writeString(temp, "runtime=" + plugin.getConfig().getString("worlds.runtime", "storm_arena")
                + System.lineSeparator() + "template=" + plugin.getConfig().getString("worlds.template", "storm_template")
                + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        try {
            Files.move(temp, marker, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.move(temp, marker, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    void resetFromTemplate(Consumer<Throwable> completion) {
        if (resetting) { completion.accept(new IllegalStateException("Arena reset is already running")); return; }
        resetting = true;
        try {
            if (!hasPendingReset()) markDirty();
            World template = Bukkit.getWorld(plugin.getConfig().getString("worlds.template", "storm_template"));
            if (template != null) {
                if (!template.getPlayers().isEmpty()) throw new IllegalStateException("Template world has players; refusing to copy a live template");
                if (!Bukkit.unloadWorld(template, true)) throw new IllegalStateException("Bukkit refused to unload template world");
            }
            World loaded = runtime();
            if (loaded != null && !Bukkit.unloadWorld(loaded, true))
                throw new IllegalStateException("Bukkit refused to unload runtime world");
        } catch (Throwable ex) {
            resetting = false;
            completion.accept(ex);
            return;
        }
        String runtimeName = plugin.getConfig().getString("worlds.runtime", "");
        String templateName = plugin.getConfig().getString("worlds.template", "");
        Path container = Bukkit.getWorldContainer().toPath().toAbsolutePath().normalize();
        Path runtimePath, templatePath, stagingPath, backupPath;
        try {
            runtimePath = childPath(container, runtimeName);
            templatePath = childPath(container, templateName);
            Path dataPath = plugin.getDataFolder().toPath().toAbsolutePath().normalize();
            Files.createDirectories(dataPath);
            stagingPath = childPath(dataPath, runtimeName + ".arena-staging");
            backupPath = childPath(dataPath, runtimeName + ".arena-backup");
        } catch (Throwable ex) {
            resetting = false;
            completion.accept(ex);
            return;
        }
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Throwable failure = null;
            try {
                if (!Files.isDirectory(templatePath) || !Files.isRegularFile(templatePath.resolve("level.dat")))
                    throw new IOException("Template world folder or level.dat is missing: " + templatePath);
                deleteTree(stagingPath);
                copyTree(templatePath, stagingPath);
                if (!Files.isRegularFile(stagingPath.resolve("level.dat")))
                    throw new IOException("Staged world is incomplete");
                if (Files.exists(runtimePath, LinkOption.NOFOLLOW_LINKS)) {
                    deleteTree(backupPath);
                    movePath(runtimePath, backupPath);
                }
                try {
                    movePath(stagingPath, runtimePath);
                } catch (Throwable ex) {
                    if (!Files.exists(runtimePath, LinkOption.NOFOLLOW_LINKS) && Files.exists(backupPath, LinkOption.NOFOLLOW_LINKS))
                        movePath(backupPath, runtimePath);
                    throw ex;
                }
            } catch (Throwable ex) {
                failure = ex;
            }
            Throwable result = failure;
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    if (result != null) {
                        completion.accept(result);
                        return;
                    }
                    World restored = Bukkit.createWorld(new WorldCreator(runtimeName));
                    if (restored == null) throw new IllegalStateException("Bukkit could not load regenerated runtime world");
                    prepareWorld();
                    Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                        Throwable cleanupFailure = null;
                        try { deleteTree(backupPath); }
                        catch (Throwable ex) { cleanupFailure = ex; }
                        Throwable resultAfterCleanup = cleanupFailure;
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            try {
                                if (resultAfterCleanup != null) {
                                    completion.accept(resultAfterCleanup);
                                    return;
                                }
                                Files.deleteIfExists(plugin.getDataFolder().toPath().resolve("arena-reset.pending"));
                                completion.accept(null);
                            } catch (Throwable ex) {
                                completion.accept(ex);
                            } finally {
                                resetting = false;
                            }
                        });
                    });
                } catch (Throwable ex) {
                    resetting = false;
                    completion.accept(ex);
                }
            });
        });
    }

    private Path childPath(Path container, String name) throws IOException {
        if (name == null || !name.matches("[A-Za-z0-9._-]+") || name.equals(".") || name.equals(".."))
            throw new IOException("Unsafe world folder name: " + name);
        Path path = container.resolve(name).normalize();
        if (!path.getParent().equals(container)) throw new IOException("World path escapes the world container");
        return path;
    }

    private void copyTree(Path source, Path target) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(dir)) throw new IOException("Template contains a symbolic link");
                String name = dir.getFileName() == null ? "" : dir.getFileName().toString();
                if (Set.of("playerdata", "stats", "advancements").contains(name)) return FileVisitResult.SKIP_SUBTREE;
                Files.createDirectories(target.resolve(source.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(file)) throw new IOException("Template contains a symbolic link");
                if (Set.of("uid.dat", "session.lock").contains(file.getFileName().toString())) return FileVisitResult.CONTINUE;
                Files.copy(file, target.resolve(source.relativize(file)), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void deleteTree(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(path, new SimpleFileVisitor<>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                if (error != null) throw error;
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void movePath(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            return;
        } catch (AtomicMoveNotSupportedException ex) {
            try {
                Files.move(source, target);
                return;
            } catch (FileSystemException crossDevice) {
                copyAndRemove(source, target, crossDevice);
            }
        } catch (FileSystemException crossDevice) {
            copyAndRemove(source, target, crossDevice);
        }
    }

    private void copyAndRemove(Path source, Path target, IOException moveFailure) throws IOException {
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            FileAlreadyExistsException existing = new FileAlreadyExistsException(target.toString());
            existing.addSuppressed(moveFailure);
            throw existing;
        }
        try {
            copyTree(source, target);
            if (Files.isRegularFile(source.resolve("level.dat")) && !Files.isRegularFile(target.resolve("level.dat")))
                throw new IOException("Cross-volume world copy is incomplete");
            deleteTree(source);
        } catch (IOException copyFailure) {
            try { deleteTree(target); } catch (IOException cleanupFailure) { copyFailure.addSuppressed(cleanupFailure); }
            copyFailure.addSuppressed(moveFailure);
            throw copyFailure;
        }
    }

    Location lobbySpawn() {
        World world = lobby();
        return world == null ? null : world.getSpawnLocation().clone().add(0.5, 0, 0.5);
    }

    boolean validBounds() {
        return Math.abs(plugin.getConfig().getInt("arena.bounds.max.x") - plugin.getConfig().getInt("arena.bounds.min.x")) >= 32
                && Math.abs(plugin.getConfig().getInt("arena.bounds.max.z") - plugin.getConfig().getInt("arena.bounds.min.z")) >= 32
                && plugin.getConfig().getInt("arena.bounds.max.y") > plugin.getConfig().getInt("arena.bounds.min.y");
    }

    boolean contains(double x, double z, double diameter) {
        double half = diameter / 2.0;
        return x - half >= plugin.getConfig().getInt("arena.bounds.min.x")
                && x + half <= plugin.getConfig().getInt("arena.bounds.max.x")
                && z - half >= plugin.getConfig().getInt("arena.bounds.min.z")
                && z + half <= plugin.getConfig().getInt("arena.bounds.max.z");
    }

    void prepareWorld() {
        World world = runtime();
        if (world == null) throw new IllegalStateException("Runtime world is not loaded");
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        enforceMobPolicy(world);
        world.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        world.setGameRule(GameRules.SPAWN_PATROLS, false);
        world.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        world.setGameRule(GameRules.MOB_GRIEFING, false);
        world.setGameRule(GameRules.KEEP_INVENTORY, false);
        world.setGameRule(GameRules.PVP, true);
        world.setStorm(false);
        world.setThundering(false);
        world.setTime(6000);
        world.getWorldBorder().setCenter(plugin.getConfig().getDouble("arena.border.center-x"),
                plugin.getConfig().getDouble("arena.border.center-z"));
        world.getWorldBorder().setSize(plugin.getConfig().getDouble("arena.border.diameter", 128));
        world.getWorldBorder().setDamageAmount(0);
        for (Entity entity : world.getEntities()) removeRuntimeTransientEntity(entity);
    }

    void enforceMobPolicy(World world) {
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        for (Entity entity : world.getEntities())
            if (MobSpawnPolicy.blocks(entity)) entity.remove();
    }

    void cleanLoadedChunk(Chunk chunk) {
        for (Entity entity : chunk.getEntities()) {
            if (MobSpawnPolicy.blocks(entity)) entity.remove();
            else if (chunk.getWorld() == runtime()) removeRuntimeTransientEntity(entity);
        }
    }

    private void removeRuntimeTransientEntity(Entity entity) {
        if (entity.getType() == EntityType.ITEM || MobSpawnPolicy.blocks(entity)
                || Set.of("GHAST", "PHANTOM", "BLAZE", "SLIME", "MAGMA_CUBE", "SHULKER", "ENDER_DRAGON",
                "WITHER", "WARDEN", "HOGLIN", "ZOGLIN", "PIGLIN_BRUTE", "VEX", "RAVAGER", "GUARDIAN",
                "ELDER_GUARDIAN", "SILVERFISH", "ENDERMITE", "BREEZE").contains(entity.getType().name()))
            entity.remove();
    }

    List<Location> findSpawns(int required, double diameter) {
        World world = runtime();
        if (world == null || !contains(plugin.getConfig().getDouble("arena.border.center-x"),
                plugin.getConfig().getDouble("arena.border.center-z"), diameter)) return List.of();
        List<Location> candidates = new ArrayList<>();
        for (Map<?, ?> raw : plugin.getConfig().getMapList("arena.spawns")) {
            try {
                double x = number(raw.get("x")), z = number(raw.get("z"));
                double configuredY = number(raw.get("y"));
                if (configuredY != Math.rint(configuredY)) throw new IllegalArgumentException("spawn Y must be an integer");
                int y = (int) configuredY;
                world.getChunkAt(((int) Math.floor(x)) >> 4, ((int) Math.floor(z)) >> 4);
                Location loc = safeLocation(world, x, y, z);
                if (loc == null) {
                    int surfaceY = world.getHighestBlockYAt((int) Math.floor(x), (int) Math.floor(z)) + 1;
                    loc = safeLocation(world, x, surfaceY, z);
                }
                Location candidate = loc;
                if (candidate != null && inConfiguredBounds(x, candidate.getBlockY(), z) && insideBorder(x, z, diameter)
                        && candidates.stream().noneMatch(p -> p.distanceSquared(candidate) < separationSquared()))
                    candidates.add(candidate);
            } catch (RuntimeException ex) {
                plugin.getLogger().warning("Ignoring invalid configured arena spawn: " + ex.getMessage());
            }
        }
        int attempts = plugin.getConfig().getInt("arena.spawn-search-attempts", 500);
        int minX = plugin.getConfig().getInt("arena.bounds.min.x"), maxX = plugin.getConfig().getInt("arena.bounds.max.x");
        int minZ = plugin.getConfig().getInt("arena.bounds.min.z"), maxZ = plugin.getConfig().getInt("arena.bounds.max.z");
        double cx = plugin.getConfig().getDouble("arena.border.center-x"), cz = plugin.getConfig().getDouble("arena.border.center-z");
        double half = diameter / 2.0 - 4;
        Random random = new Random();
        for (int attempt = 0; candidates.size() < required && attempt < attempts; attempt++) {
            double x = Math.floor(Math.max(minX + 1, Math.min(maxX - 1, cx + (random.nextDouble() * 2 - 1) * half)) + 0.5) + 0.5;
            double z = Math.floor(Math.max(minZ + 1, Math.min(maxZ - 1, cz + (random.nextDouble() * 2 - 1) * half)) + 0.5) + 0.5;
            if (!world.isChunkLoaded(((int) x) >> 4, ((int) z) >> 4)) continue;
            int y = world.getHighestBlockYAt((int) x, (int) z) + 1;
            Location loc = safeLocation(world, x, y, z);
            if (loc != null && inConfiguredBounds(x, y, z) && insideBorder(x, z, diameter)
                    && candidates.stream().noneMatch(p -> p.distanceSquared(loc) < separationSquared())) candidates.add(loc);
        }
        return candidates.size() < required ? List.of() : List.copyOf(candidates.subList(0, required));
    }

    boolean isSafeSpawn(Location location) {
        World world = runtime();
        if (world == null || location.getWorld() != world) return false;
        double x = location.getX(), z = location.getZ();
        int y = location.getBlockY();
        double diameter = plugin.getConfig().getDouble("arena.border.diameter", 128);
        return inConfiguredBounds(x, y, z) && insideBorder(x, z, diameter)
                && safeLocation(world, x, y, z) != null;
    }

    private Location safeLocation(World world, double x, int y, double z) {
        int minY = Math.max(plugin.getConfig().getInt("arena.vertical.min-y", 1), world.getMinHeight() + 1);
        int maxY = Math.min(plugin.getConfig().getInt("arena.vertical.max-y", world.getMaxHeight() - 1), world.getMaxHeight() - 2);
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (y < minY || y + 1 > maxY || y <= world.getMinHeight() || !world.isChunkLoaded(bx >> 4, bz >> 4))
            return null;
        Block floor = world.getBlockAt(bx, y - 1, bz);
        Block feet = world.getBlockAt(bx, y, bz), head = world.getBlockAt(bx, y + 1, bz);
        if (!floor.getType().isSolid() || !feet.getType().isAir() || !head.getType().isAir()
                || dangerous(floor.getType()) || dangerous(feet.getType()) || dangerous(head.getType())) return null;
        return new Location(world, x, y, z);
    }

    private boolean insideBorder(double x, double z, double diameter) {
        double half = diameter / 2.0 - 4.0;
        return Math.abs(x - plugin.getConfig().getDouble("arena.border.center-x")) <= half
                && Math.abs(z - plugin.getConfig().getDouble("arena.border.center-z")) <= half;
    }

    private boolean dangerous(Material material) {
        String n = material.name();
        return material == Material.LAVA || material == Material.FIRE || material == Material.SOUL_FIRE
                || material == Material.MAGMA_BLOCK || material == Material.CACTUS || material == Material.POWDER_SNOW
                || n.contains("CAMPFIRE") || n.contains("BERRY_BUSH") || n.contains("SWEET_BERRY");
    }

    private boolean inConfiguredBounds(double x, double y, double z) {
        return x >= plugin.getConfig().getInt("arena.bounds.min.x") && x <= plugin.getConfig().getInt("arena.bounds.max.x")
                && y >= plugin.getConfig().getInt("arena.bounds.min.y") && y <= plugin.getConfig().getInt("arena.bounds.max.y")
                && z >= plugin.getConfig().getInt("arena.bounds.min.z") && z <= plugin.getConfig().getInt("arena.bounds.max.z");
    }

    private double separationSquared() {
        double d = plugin.getConfig().getDouble("arena.minimum-spawn-separation", 12);
        return d * d;
    }

    private double number(Object value) {
        if (!(value instanceof Number n)) throw new IllegalArgumentException("coordinate is not numeric");
        return n.doubleValue();
    }
}
