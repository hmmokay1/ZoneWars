package com.stormroyale;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.boss.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;
import io.papermc.paper.event.player.PlayerShieldDisableEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;

import java.io.IOException;
import java.util.*;

public final class StormRoyalePlugin extends JavaPlugin implements Listener, TabCompleter {
    private final LinkedHashSet<UUID> queue = new LinkedHashSet<>();
    private final LinkedHashSet<UUID> active = new LinkedHashSet<>();
    private final Set<UUID> eliminated = new HashSet<>();
    private final Set<UUID> authorizedTeleports = new HashSet<>();
    private final Map<UUID, Long> undergroundWarnings = new HashMap<>();
    private final Map<UUID, Map<CleanupService.Key, Material>> lethalWebSnapshots = new HashMap<>();
    private final Map<String, Integer> surfaceCache = new HashMap<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private ArenaService arena;
    private KitService kit;
    private PlayerLayouts layouts;
    private PlayerStateStore playerStates;
    private KitEditor editor;
    private MatchVoting voting;
    private MatchVoteMenu voteMenu;
    private LootService loot;
    private CleanupService cleanup;
    private NamespacedKey queueItem;
    private NamespacedKey editorItem;
    private MatchVoting.Result matchRules = MatchVoting.Result.defaults();
    private MatchPhase phase = MatchPhase.WAITING;
    private long matchId;
    private long matchStartedAt;
    private long lastDamageAt;
    private int countdown;
    private int expansionCount;
    private int shrinkPhase;
    private int cleanupElapsed;
    private double outsideDamage;
    private long finalStormStartedAt;
    private final Set<String> visitedWaypoints = new HashSet<>();
    private WorldBorder border;
    private BossBar bossBar;
    private double stormCenterX;
    private double stormCenterZ;
    private int movingPoints;
    private boolean endingAnnounced;
    private boolean survivorCheckScheduled;
    private boolean testMode;
    private BukkitTask countdownTask;
    private boolean ready;
    private String startupLobbyWorld;
    private String startupTemplateWorld;
    private String startupRuntimeWorld;

    @Override public void onEnable() {
        testMode = false;
        saveDefaultConfig();
        List<String> errors = ConfigurationCheck.validate(this);
        if (!errors.isEmpty()) {
            errors.forEach(message -> getLogger().severe("Configuration error: " + message));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        startupLobbyWorld = getConfig().getString("worlds.lobby");
        startupTemplateWorld = getConfig().getString("worlds.template");
        startupRuntimeWorld = getConfig().getString("worlds.runtime");
        arena = new ArenaService(this);
        kit = new KitService(this);
        layouts = new PlayerLayouts(this);
        playerStates = new PlayerStateStore(this);
        editor = new KitEditor(this, kit, layouts);
        voting = new MatchVoting();
        voteMenu = new MatchVoteMenu(this, voting);
        loot = new LootService(this);
        cleanup = new CleanupService(this);
        queueItem = new NamespacedKey(this, "queue_toggle");
        editorItem = new NamespacedKey(this, "kit_editor");
        Objects.requireNonNull(getCommand("queue")).setExecutor(this);
        Objects.requireNonNull(getCommand("stormadmin")).setExecutor(this);
        Objects.requireNonNull(getCommand("queue")).setTabCompleter(this);
        Objects.requireNonNull(getCommand("stormadmin")).setTabCompleter(this);
        getServer().getPluginManager().registerEvents(this, this);
        for (World world : Bukkit.getWorlds()) arena.enforceMobPolicy(world);
        registerCitizensHook();
        if (!arena.validBounds()) {
            getLogger().severe("Arena bounds are too small or invalid; queue remains disabled.");
            return;
        }
        if (arena.ensureLobbyLoaded() == null) {
            getLogger().severe("Could not load the configured lobby world; queue remains disabled.");
            return;
        }
        World existingRuntime = arena.runtime();
        for (Player player : Bukkit.getOnlinePlayers())
            if (playerStates.contains(player.getUniqueId()) || player.getWorld() == existingRuntime)
                returnToLobby(player);
        ready = false;
        phase = MatchPhase.RESETTING;
        boolean recovering = arena.hasPendingReset();
        try {
            if (recovering && !arena.pendingResetMatchesConfiguration()) {
                getLogger().severe("A pending arena reset was created for different runtime/template world names; queue remains locked.");
                return;
            }
        } catch (IOException ex) {
            getLogger().severe("Could not read the pending arena reset marker; queue remains locked: " + ex.getMessage());
            return;
        }
        arena.resetFromTemplate(error -> {
            if (error != null) {
                getLogger().severe((recovering ? "Crash recovery" : "Initial runtime generation")
                        + " failed; queue remains locked: " + error);
                error.printStackTrace();
                return;
            }
            phase = MatchPhase.WAITING;
            ready = true;
            getLogger().info(recovering ? "Recovered the runtime arena from its immutable template."
                    : "Generated the runtime arena from its immutable template.");
        });
    }

    @Override public void onDisable() {
        cancelTasks();
        testMode = false;
        removeBossBar();
        World runtime = arena == null ? null : arena.runtime();
        if (runtime != null)
            for (Player player : new ArrayList<>(runtime.getPlayers())) returnToLobby(player);
        if (cleanup != null) cleanup.clear();
    }

    ArenaService arena() { return arena; }
    boolean isActive(UUID id) { return active.contains(id) && !eliminated.contains(id); }
    boolean canVote(Player player) {
        return ready && !voting.isLocked()
               && phase == MatchPhase.COUNTDOWN
                && queue.contains(player.getUniqueId()) && player.getWorld() == arena.lobby();
    }
    List<UUID> queuedPlayerIds() { return List.copyOf(queue); }
    void voteUpdated() { updateQueue(); }
    private int minimumPlayers() {
        return TestModeRules.minimumPlayers(getConfig().getInt("queue.minimum-players", 2), testMode);
    }
    private double testTimingScale() {
        return testMode ? getConfig().getDouble("test-mode.phase-timing-scale", 0.1) : 1.0;
    }
    private long scaledSeconds(long seconds) {
        return TestModeRules.scaledSeconds(seconds, testMode, testTimingScale());
    }
    private long seconds(String path, long fallback) {
        return scaledSeconds(getConfig().getLong(path, fallback));
    }
    private boolean canToggleTestMode() {
        return TestModeRules.canToggle(phase, ready, queue.isEmpty(), active.isEmpty() && eliminated.isEmpty(),
                phase == MatchPhase.RESETTING, countdownTask != null);
    }
    boolean isActiveGameplay() {
        return phase == MatchPhase.EXPANDING || phase == MatchPhase.SHRINKING_STORM
                || phase == MatchPhase.MOVING_STORM || phase == MatchPhase.FINAL_STORM;
    }
    private boolean isMatchPhaseLocked() {
        return phase != MatchPhase.WAITING && phase != MatchPhase.COUNTDOWN;
    }

    @Override public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return CommandSuggestions.complete(command.getName(), args,
                sender.hasPermission("stormroyale.queue"),
                sender.hasPermission("stormroyale.admin"),
                sender.hasPermission("stormroyale.admin.testmode"));
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equalsIgnoreCase("queue")) {
            if (!(sender instanceof Player player)) { sender.sendMessage("Players only."); return true; }
            if (!ready) { player.sendMessage("ZoneWars is not ready; check the server log and configuration."); return true; }
            if (!player.hasPermission("stormroyale.queue")) {
                player.sendMessage("You do not have permission to queue.");
                return true;
            }
            if (args.length == 1 && args[0].equalsIgnoreCase("vote")) {
                if (!queue.contains(player.getUniqueId())) {
                    player.sendMessage("Join the queue before reopening the vote.");
                } else if (phase == MatchPhase.WAITING) {
                    player.sendMessage("Voting opens when enough players have queued.");
                } else if (phase != MatchPhase.COUNTDOWN) {
                    player.sendMessage("Voting is closed for this match.");
                } else voteMenu.open(player);
                return true;
            }
            toggleQueue(player);
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("testmode")) {
            if (!sender.hasPermission("stormroyale.admin.testmode")) {
                sender.sendMessage("You do not have permission.");
                return true;
            }
            if (args.length != 2 || !(args[1].equalsIgnoreCase("on") || args[1].equalsIgnoreCase("off"))) {
                sender.sendMessage("Usage: /stormadmin testmode <on|off>");
                return true;
            }
            if (!canToggleTestMode()) {
                sender.sendMessage("Test mode can only be toggled while ready, idle, with an empty queue and no active match or reset.");
                return true;
            }
            boolean enabled = args[1].equalsIgnoreCase("on");
            testMode = enabled;
            sender.sendMessage("ZoneWars test mode is " + (testMode ? "ON" : "OFF")
                    + ". Server authentication is unchanged.");
            return true;
        }
        if (!sender.hasPermission("stormroyale.admin")) { sender.sendMessage("You do not have permission."); return true; }
        if (args.length > 0 && args[0].equalsIgnoreCase("arena")) {
            handleArenaCommand(sender, args);
            return true;
        }
        if (args.length != 1) { sender.sendMessage("Usage: /stormadmin <status|reload|reset|testmode>"); return true; }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "status" -> sender.sendMessage("Phase=" + phase + ", queue=" + queue.size() + ", active=" + active.size()
                    + ", matchId=" + matchId + ", ready=" + ready + ", testMode=" + (testMode ? "ON" : "OFF")
                    + ", minimumPlayers=" + minimumPlayers());
            case "reload" -> {
                if (phase != MatchPhase.WAITING || !active.isEmpty()) { sender.sendMessage("Reload is only allowed while idle."); return true; }
                String previous = getConfig().saveToString();
                reloadConfig();
                List<String> errors = ConfigurationCheck.validate(this);
                if (!errors.isEmpty()) {
                    errors.forEach(message -> sender.sendMessage("Configuration error: " + message));
                    try { getConfig().loadFromString(previous); }
                    catch (org.bukkit.configuration.InvalidConfigurationException ex) {
                        ready = false;
                        getLogger().severe("Could not restore the previous configuration: " + ex.getMessage());
                    }
                } else if (!Objects.equals(startupLobbyWorld, getConfig().getString("worlds.lobby"))
                        || !Objects.equals(startupTemplateWorld, getConfig().getString("worlds.template"))
                        || !Objects.equals(startupRuntimeWorld, getConfig().getString("worlds.runtime"))) {
                    try { getConfig().loadFromString(previous); }
                    catch (org.bukkit.configuration.InvalidConfigurationException ex) {
                        ready = false;
                        getLogger().severe("Could not restore the previous configuration: " + ex.getMessage());
                    }
                    sender.sendMessage("World names cannot be changed by reload; restart the server to apply them.");
                } else {
                    if (arena.ensureLobbyLoaded() == null || arena.ensureRuntimeLoaded() == null || !arena.validBounds()) {
                        ready = false;
                        sender.sendMessage("Configuration loaded, but the configured worlds or bounds are unavailable; queue remains disabled.");
                    } else {
                        ready = true;
                        sender.sendMessage("ZoneWars configuration reloaded.");
                    }
                }
            }
            case "reset" -> {
                if (phase != MatchPhase.WAITING || !active.isEmpty()) { sender.sendMessage("Reset is only allowed while idle."); return true; }
                queue.clear();
                resetMatchWorld(sender);
            }
            default -> sender.sendMessage("Usage: /stormadmin <status|reload|reset|testmode>");
        }
        return true;
    }

    private void handleArenaCommand(CommandSender sender, String[] args) {
        if (!arenaSetupAllowed()) {
            sender.sendMessage("Arena setup commands are only available while ready, idle, with an empty queue.");
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("list")) {
            sender.sendMessage("Configured spawns: " + getConfig().getMapList("arena.spawns"));
            sender.sendMessage("Configured loot chests: " + getConfig().getMapList("arena.loot-chests"));
            return;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Arena addspawn/addchest commands must be used by a player in the runtime arena.");
            return;
        }
        if (player.getWorld() != arena.runtime()) {
            sender.sendMessage("Go to the runtime arena before recording spawn or chest locations.");
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("addspawn")) {
            addArenaSpawn(player);
            return;
        }
        if (args.length == 2 && args[1].equalsIgnoreCase("addchest")) {
            addArenaChest(player);
            return;
        }
        sender.sendMessage("Usage: /stormadmin arena <addspawn|addchest|list>");
    }

    private boolean arenaSetupAllowed() {
        return ready && phase == MatchPhase.WAITING && queue.isEmpty()
                && active.isEmpty() && !arena.hasPendingReset();
    }

    private void addArenaSpawn(Player player) {
        List<Map<String, Object>> spawns = coordinateEntries("arena.spawns");
        if (spawns.size() >= 32) {
            player.sendMessage("The arena already has 32 configured spawn points.");
            return;
        }
        Location location = player.getLocation();
        double x = location.getBlockX() + 0.5;
        double z = location.getBlockZ() + 0.5;
        int y = location.getBlockY();
        Location spawn = new Location(location.getWorld(), x, y, z);
        if (!arena.isSafeSpawn(spawn)) {
            player.sendMessage("Stand on a safe, solid floor inside the initial border to add a spawn.");
            return;
        }
        double separation = getConfig().getDouble("arena.minimum-spawn-separation", 12);
        for (Map<String, Object> existing : spawns) {
            double dx = x - ((Number) existing.get("x")).doubleValue();
            double dz = z - ((Number) existing.get("z")).doubleValue();
            if (dx * dx + dz * dz < separation * separation) {
                player.sendMessage("A configured spawn is too close; minimum separation is " + separation + " blocks.");
                return;
            }
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("x", x);
        entry.put("y", y);
        entry.put("z", z);
        spawns.add(entry);
        saveArenaCoordinates(player, "arena.spawns", spawns,
                "Added safe spawn at " + x + ", " + y + ", " + z + ".");
    }

    private void addArenaChest(Player player) {
        List<Map<String, Object>> chests = coordinateEntries("arena.loot-chests");
        if (chests.size() >= 12) {
            player.sendMessage("The arena already has 12 configured loot chests.");
            return;
        }
        Block block = player.getTargetBlockExact(6);
        if (block == null || block.getType() != Material.CHEST) {
            player.sendMessage("Look directly at a single chest within 6 blocks.");
            return;
        }
        if (!(block.getState() instanceof org.bukkit.block.Chest chest)
                || chest.getBlockInventory().getSize() != 27
                || !block.getRelative(BlockFace.UP).isPassable()
                || List.of(BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST).stream()
                .noneMatch(face -> block.getRelative(face).isPassable())) {
            player.sendMessage("That chest must be a single, accessible chest.");
            return;
        }
        int x = block.getX(), y = block.getY(), z = block.getZ();
        if (x < getConfig().getInt("arena.bounds.min.x") || x > getConfig().getInt("arena.bounds.max.x")
                || y < getConfig().getInt("arena.bounds.min.y") || y > getConfig().getInt("arena.bounds.max.y")
                || z < getConfig().getInt("arena.bounds.min.z") || z > getConfig().getInt("arena.bounds.max.z")) {
            player.sendMessage("That chest is outside the configured arena bounds.");
            return;
        }
        for (Map<String, Object> existing : chests) {
            if (((Number) existing.get("x")).intValue() == x && ((Number) existing.get("y")).intValue() == y
                    && ((Number) existing.get("z")).intValue() == z) {
                player.sendMessage("That chest is already configured.");
                return;
            }
        }
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("x", x);
        entry.put("y", y);
        entry.put("z", z);
        chests.add(entry);
        saveArenaCoordinates(player, "arena.loot-chests", chests,
                "Added loot chest at " + x + ", " + y + ", " + z
                        + ". Ensure the same chest exists at this position in the immutable template world.");
    }

    private List<Map<String, Object>> coordinateEntries(String path) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<?, ?> raw : getConfig().getMapList(path)) {
            Map<String, Object> entry = new LinkedHashMap<>();
            raw.forEach((key, value) -> entry.put(String.valueOf(key), value));
            result.add(entry);
        }
        return result;
    }

    private void saveArenaCoordinates(Player player, String path, List<Map<String, Object>> entries, String success) {
        Object previous = getConfig().get(path);
        getConfig().set(path, entries);
        try {
            getConfig().save(new java.io.File(getDataFolder(), "config.yml"));
            player.sendMessage(success);
        } catch (IOException ex) {
            getConfig().set(path, previous);
            getLogger().severe("Could not save arena setup at " + path + ": " + ex.getMessage());
            player.sendMessage("Could not save arena setup. Check the server log.");
        }
    }

    private void toggleQueue(Player player) {
        if (phase != MatchPhase.WAITING && phase != MatchPhase.COUNTDOWN) {
            player.sendMessage("A match is in progress.");
            return;
        }
        if (player.getWorld() != arena.lobby()) {
            player.sendMessage("Join the queue from the lobby.");
            return;
        }
        if (queue.remove(player.getUniqueId())) {
            voting.remove(player.getUniqueId());
            voteMenu.closeFor(player);
            player.sendMessage(message("queue-left", "&eYou left the queue."));
            giveLobbyItems(player);
            updateQueue();
            return;
        }
        if (queue.size() >= getConfig().getInt("queue.maximum-players", 8)) {
            player.sendMessage("The queue is full.");
            return;
        }
        queue.add(player.getUniqueId());
        removeLobbyToken(player, queueItem);
        placeLobbyItem(player, getConfig().getInt("lobby-items.queue-slot", 5) - 1, queueItem());
        player.sendMessage(message("queue-joined", "&aYou joined the queue. Players: {players}/{max}")
                .replace("{players}", Integer.toString(queue.size()))
                .replace("{max}", Integer.toString(getConfig().getInt("queue.maximum-players", 8))));
        updateQueue();
        voteMenu.openIfNeeded(player);
    }

    private void updateQueue() {
        queue.removeIf(id -> {
            Player p = Bukkit.getPlayer(id);
            return p == null || !p.isOnline() || p.getWorld() != arena.lobby();
        });
        voting.retainQueued(queue);
        voteMenu.refresh();
        int min = minimumPlayers();
        if (queue.size() < min) {
            if (phase == MatchPhase.COUNTDOWN) {
                phase = MatchPhase.WAITING;
                countdown = 0;
                cancelCountdownTask();
                voting.reset();
                voteMenu.closeAll();
                broadcast("&eZoneWars countdown cancelled: not enough players.");
            }
            return;
        }
        if (phase == MatchPhase.WAITING) {
            phase = MatchPhase.COUNTDOWN;
            countdown = TestModeRules.queueCountdown(getConfig().getInt("queue.countdown-seconds", 30),
                    getConfig().getInt("test-mode.queue-countdown-seconds", 5), testMode);
            scheduleCountdown(matchId);
            broadcast("&bMatch found! Vote before the countdown ends.");
            voteMenu.openQueued();
        }
        if (queue.size() >= getConfig().getInt("queue.maximum-players", 8) && phase == MatchPhase.COUNTDOWN && countdown > 5) {
            countdown = 5;
            broadcast("&bQueue full. Match starts in 5 seconds.");
        }
        tryStartWhenAllVoted();
    }

    private void tryStartWhenAllVoted() {
        if (phase != MatchPhase.COUNTDOWN || voting.isLocked()
                || queue.size() < minimumPlayers()
                || !voting.allVoted(queue)) return;
        long id = matchId;
        cancelCountdownTask();
        broadcast("&bAll queued players voted. The match is starting now.");
        startMatch(id);
    }

    private void scheduleCountdown(long id) {
        cancelCountdownTask();
        countdownTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (id != matchId || phase != MatchPhase.COUNTDOWN) {
                cancelCountdownTask();
                return;
            }
            updateQueue();
            if (phase != MatchPhase.COUNTDOWN) return;
            if (countdown <= 0) {
                cancelCountdownTask();
                startMatch(id);
                return;
            }
            if (countdown <= 5 || countdown % 10 == 0) broadcast("&bZoneWars starts in " + countdown + " seconds.");
            countdown--;
        }, 20L, 20L);
        tasks.add(countdownTask);
    }

    private void startMatch(long id) {
        if (id != matchId || phase != MatchPhase.COUNTDOWN) return;
        phase = MatchPhase.STARTING;
        List<Player> players = queue.stream().map(Bukkit::getPlayer).filter(Objects::nonNull)
                .filter(Player::isOnline).filter(player -> player.getWorld() == arena.lobby()).toList();
        Set<UUID> lockedVoters = new LinkedHashSet<>(players.stream().map(Player::getUniqueId).toList());
        matchRules = voting.lock(lockedVoters);
        voteMenu.closeAll();
        queue.clear();
        int minimum = minimumPlayers();
        if (players.size() < minimum || arena.runtime() == null || arena.lobby() == null) {
            abortStart(players, "The arena or lobby is unavailable, or too few players remain.");
            return;
        }
        try {
            players.forEach(Player::closeInventory);
            playerStates.capture(players);
            arena.markDirty();
            arena.prepareWorld();
            double diameter = getConfig().getDouble("arena.border.diameter", 128);
            List<Location> spawns = arena.findSpawns(players.size(), diameter);
            if (spawns.size() != players.size()) {
                abortStart(players, "Not enough safe, separated arena spawns are configured.");
                return;
            }
            matchId++;
            long runtimeId = matchId;
            active.clear(); eliminated.clear(); undergroundWarnings.clear(); surfaceCache.clear(); lethalWebSnapshots.clear();
            active.addAll(players.stream().map(Player::getUniqueId).toList());
            matchStartedAt = System.currentTimeMillis();
            lastDamageAt = matchStartedAt;
            outsideDamage = getConfig().getDouble("storm.outside-damage-hearts-per-second", 0.5) * 2.0;
            expansionCount = 0; shrinkPhase = 0; movingPoints = 0; cleanupElapsed = 0; endingAnnounced = false;
            visitedWaypoints.clear();
            stormCenterX = getConfig().getDouble("arena.border.center-x");
            stormCenterZ = getConfig().getDouble("arena.border.center-z");
            border = arena.runtime().getWorldBorder();
            border.setCenter(stormCenterX, stormCenterZ);
            border.setSize(diameter);
            border.setDamageAmount(0);
            border.setDamageBuffer(getConfig().getDouble("storm.border-damage-buffer", 0));
            if (!loot.generate(runtimeId)) {
                abortStart(players, "Configure 8-12 unique, accessible single-block loot chests inside the arena.");
                return;
            }
            for (int i = 0; i < players.size(); i++) preparePlayer(players.get(i), spawns.get(i));
            createBossBar();
            broadcast("&bMatch rules: shields " + (matchRules.shieldsEnabled() ? "on" : "off")
                    + ", vanilla shield stun " + (matchRules.shieldStunEnabled() ? "on" : "off") + ".");
            broadcast("&bZoneWars has started! Grace period: "
                    + seconds("queue.grace-seconds", 10) + " seconds.");
            phase = MatchPhase.EXPANDING;
            scheduleGameplay(runtimeId);
            scheduleExpansion(runtimeId);
            scheduleCleanup(runtimeId);
        } catch (Exception ex) {
            getLogger().severe("Unable to start match " + id + ": " + ex);
            ex.printStackTrace();
            abortStart(players, "Match preparation failed; returning everyone to the lobby.");
        }
    }

    private void preparePlayer(Player player, Location spawn) {
        clearPlayer(player);
        authorizedTeleport(player, spawn);
        player.setGameMode(GameMode.SURVIVAL);
        if (matchRules.shieldsEnabled()) player.getInventory().setItemInOffHand(new ItemStack(Material.SHIELD));
        kit.giveKit(player, layouts);
        player.setHealth(player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        player.setFoodLevel(20);
        player.setSaturation(20);
        player.setFireTicks(0);
        player.setFallDistance(0);
    }

    private void abortStart(List<Player> players, String reason) {
        active.clear(); eliminated.clear(); lethalWebSnapshots.clear(); loot.clear(); cleanup.clear();
        voting.reset();
        matchRules = MatchVoting.Result.defaults();
        voteMenu.closeAll();
        for (Player player : players) returnToLobby(player);
        if (arena.hasPendingReset()) {
            phase = MatchPhase.RESETTING;
            ready = false;
            resetMatchWorld(Bukkit.getConsoleSender());
        } else phase = MatchPhase.WAITING;
        broadcast("&cZoneWars could not start: " + reason);
    }

    private void scheduleExpansion(long id) {
        long interval = Math.max(1, seconds("storm.expansions.interval-seconds", 120));
        BukkitTask[] expansionRef = new BukkitTask[1];
        expansionRef[0] = Bukkit.getScheduler().runTaskTimer(this, () -> safeMatchRun(id, "expansion", () -> {
            if (id != matchId || phase != MatchPhase.EXPANDING) {
                expansionRef[0].cancel();
                tasks.remove(expansionRef[0]);
                return;
            }
            int max = getConfig().getInt("storm.expansions.max-expansions", 8);
            if (expansionCount >= max) {
                beginShrink(id);
                return;
            }
            double target = getConfig().getDouble("arena.border.diameter", 128)
                    + (expansionCount + 1) * getConfig().getDouble("storm.expansions.increment", 24);
            if (!arena.contains(stormCenterX, stormCenterZ, target)) {
                broadcast("&eStorm expansion stopped at arena bounds.");
                expansionCount = max;
                expansionRef[0].cancel();
                tasks.remove(expansionRef[0]);
                beginShrink(id);
                return;
            }
            expansionCount++;
            broadcast("&bStorm expands to " + (int) target + " blocks in "
                    + seconds("storm.expansions.transition-seconds", 12) + " seconds.");
            border.changeSize(target, seconds("storm.expansions.transition-seconds", 12) * 20L);
            if (expansionCount >= max) {
                expansionRef[0].cancel();
                BukkitTask finalWait = Bukkit.getScheduler().runTaskLater(this,
                        () -> beginShrink(id), seconds("storm.expansions.transition-seconds", 12) * 20L);
                tasks.add(finalWait);
            }
        }), interval * 20L, interval * 20L);
        tasks.add(expansionRef[0]);
    }

    private void beginShrink(long id) {
        if (id != matchId || phase != MatchPhase.EXPANDING) return;
        phase = MatchPhase.SHRINKING_STORM;
        outsideDamage = getConfig().getDouble("storm.outside-damage-hearts-per-second", 0.5) * 2.0;
        long wait = seconds("storm.expansions.grace-before-shrink-seconds", 10);
        broadcast("&cThe storm is turning inward in " + wait + " seconds.");
        scheduleShrinkPhase(id, wait);
    }

    private void scheduleShrinkPhase(long id, long delay) {
        BukkitTask task = Bukkit.getScheduler().runTaskLater(this, () -> safeMatchRun(id, "storm phase", () -> {
            if (id != matchId || phase != MatchPhase.SHRINKING_STORM) return;
            List<Map<?, ?>> phases = getConfig().getMapList("storm.phases");
            if (shrinkPhase >= phases.size()) { beginMovingStorm(id); return; }
            Map<?, ?> p = phases.get(shrinkPhase);
            long wait = scaledSeconds(number(p.get("wait"), 0).longValue());
            double diameter = number(p.get("diameter"), 32).doubleValue();
            long duration = scaledSeconds(number(p.get("duration"), 30).longValue());
            outsideDamage = number(p.get("damage-hearts-per-second"), 1).doubleValue() * 2.0;
            if (!arena.contains(stormCenterX, stormCenterZ, diameter)) {
                finishMatch(null, "Arena bounds prevent the configured storm phase.");
                return;
            }
            broadcast("&cStorm phase " + (shrinkPhase + 1) + ": center "
                    + String.format(Locale.ROOT, "%.1f", stormCenterX) + ", " + String.format(Locale.ROOT, "%.1f", stormCenterZ)
                    + "; diameter " + String.format(Locale.ROOT, "%.0f", diameter) + " in " + wait + " seconds.");
            BukkitTask phaseTask = Bukkit.getScheduler().runTaskLater(this, () -> safeMatchRun(id, "storm transition", () -> {
                if (id != matchId || phase != MatchPhase.SHRINKING_STORM) return;
                broadcast("&cStorm shrinking to " + (int) diameter + " blocks.");
                border.changeSize(diameter, duration * 20L);
                shrinkPhase++;
                scheduleShrinkPhase(id, duration);
            }), wait * 20L);
            tasks.add(phaseTask);
        }), delay * 20L);
        tasks.add(task);
    }

    private void beginMovingStorm(long id) {
        if (id != matchId) return;
        phase = MatchPhase.MOVING_STORM;
        outsideDamage = getConfig().getDouble("storm.phases.4.damage-hearts-per-second", 3.0) * 2.0;
        int rotations = Math.max(2, Math.min(4, getConfig().getInt("storm.moving.rotations", 3)));
        movingPoints = rotations * 4;
        broadcast("&cThe storm is moving. Follow the safe zone!");
        moveToNextWaypoint(id);
    }

    private void moveToNextWaypoint(long id) {
        if (id != matchId || phase != MatchPhase.MOVING_STORM) return;
        if (movingPoints-- <= 0) { beginFinalStorm(id); return; }
        double diameter = border.getSize();
        double min = getConfig().getDouble("storm.moving.waypoint-min-distance", 16);
        double max = getConfig().getDouble("storm.moving.waypoint-max-distance", 32);
        Random random = new Random(id * 101 + movingPoints * 13L);
        double targetX = stormCenterX, targetZ = stormCenterZ;
        boolean found = false;
        for (int i = 0; i < 80; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double distance = min + random.nextDouble() * Math.max(0, max - min);
            double x = stormCenterX + Math.cos(angle) * distance;
            double z = stormCenterZ + Math.sin(angle) * distance;
            String waypointKey = Math.round(x * 10) + ":" + Math.round(z * 10);
            if (arena.contains(x, z, diameter) && !visitedWaypoints.contains(waypointKey)) {
                targetX = x; targetZ = z; found = true;
                visitedWaypoints.add(waypointKey);
                break;
            }
        }
        if (!found) { beginFinalStorm(id); return; }
        final double destinationX = targetX;
        final double destinationZ = targetZ;
        double startX = stormCenterX, startZ = stormCenterZ;
        long started = System.currentTimeMillis();
        long expectedMs = Math.max(1, Math.round(Math.hypot(destinationX - startX, destinationZ - startZ)
                / Math.max(1.0, getConfig().getDouble("storm.moving.speed-blocks-per-second", 2.0))
                * 1000 * testTimingScale()));
        BukkitTask[] movementRef = new BukkitTask[1];
        movementRef[0] = Bukkit.getScheduler().runTaskTimer(this, () -> safeMatchRun(id, "moving storm", () -> {
            if (id != matchId || phase != MatchPhase.MOVING_STORM) { movementRef[0].cancel(); return; }
            double progress = Math.min(1.0, (System.currentTimeMillis() - started) / (double) Math.max(1, expectedMs));
            stormCenterX = startX + (destinationX - startX) * progress;
            stormCenterZ = startZ + (destinationZ - startZ) * progress;
            border.setCenter(stormCenterX, stormCenterZ);
            updateBossBar("Moving storm", progress);
            if (progress >= 1.0) {
                movementRef[0].cancel();
                moveToNextWaypoint(id);
            }
        }), 1L, 5L);
        tasks.add(movementRef[0]);
    }

    private void beginFinalStorm(long id) {
        phase = MatchPhase.FINAL_STORM;
        finalStormStartedAt = System.currentTimeMillis();
        outsideDamage = getConfig().getDouble("storm.final.damage-hearts-per-second", 4.0) * 2.0;
        double target = getConfig().getDouble("storm.final.diameter", 4.0);
        long duration = seconds("storm.final.duration-seconds", 60);
        broadcast("&4Final storm: " + (int) target + " blocks. Sudden death is active.");
        border.changeSize(target, duration * 20L);
        BukkitTask finish = Bukkit.getScheduler().runTaskLater(this, () -> safeMatchRun(id, "final storm timeout", () -> {
            if (id == matchId && phase == MatchPhase.FINAL_STORM) resolveTimeout();
        }), duration * 20L);
        tasks.add(finish);
    }

    private void scheduleGameplay(long id) {
        BukkitTask gameplay = Bukkit.getScheduler().runTaskTimer(this, () -> safeMatchRun(id, "match controller", () -> {
            if (id != matchId || !isActiveGameplay()) return;
            long elapsed = (System.currentTimeMillis() - matchStartedAt) / 1000;
            if (elapsed >= seconds("queue.max-match-seconds", 1800)) { resolveTimeout(); return; }
            applyStormAndVerticalDamage();
            updateBossBar(phase.name().replace('_', ' '), 1.0);
        }), 20L, 20L);
        tasks.add(gameplay);
    }

    private void applyStormAndVerticalDamage() {
        if (!isActiveGameplay()) return;
        long now = System.currentTimeMillis();
        long graceEndsAt = matchStartedAt + seconds("queue.grace-seconds", 10) * 1000;
        long previousDamageAt = lastDamageAt;
        double elapsedSeconds = Math.max(0.0, (now - Math.max(previousDamageAt, graceEndsAt)) / 1000.0);
        lastDamageAt = now;
        if (elapsedSeconds == 0) return;
        boolean vulnerable = now >= graceEndsAt;
        for (UUID id : new HashSet<>(active)) {
            Player player = Bukkit.getPlayer(id);
            if (player == null || !player.isOnline() || eliminated.contains(id)) continue;
            if (!isStormWorld(player)) { authorizedTeleport(player, arena.lobbySpawn()); eliminate(player, "left the arena"); continue; }
            int minY = getConfig().getInt("arena.vertical.min-y", 1);
            int maxY = getConfig().getInt("arena.vertical.max-y", 255);
            Location playerLocation = player.getLocation();
            int y = playerLocation.getBlockY();
            String surfaceKey = playerLocation.getBlockX() + ":" + playerLocation.getBlockZ();
            int surface = surfaceCache.computeIfAbsent(surfaceKey,
                    ignored -> player.getWorld().getHighestBlockYAt(playerLocation.getBlockX(), playerLocation.getBlockZ()));
            int depthFloor = surface - getConfig().getInt("arena.vertical.max-underground-depth", 48);
            double customDamage = 0;
            if (y < Math.max(minY, depthFloor) || y > maxY) {
                long warnedUntil = undergroundWarnings.getOrDefault(id, 0L);
                if (warnedUntil == 0) {
                    player.sendMessage(color("&cReturn within the arena's vertical limits."));
                    undergroundWarnings.put(id, now
                            + seconds("arena.vertical.warning-seconds", 8) * 1000);
                } else if (vulnerable && now >= warnedUntil) {
                    double undergroundSeconds = Math.max(0, now - Math.max(previousDamageAt, Math.max(graceEndsAt, warnedUntil))) / 1000.0;
                    customDamage += getConfig().getDouble("storm.underground-damage-hearts-per-second", 1)
                            * 2.0 * undergroundSeconds;
                }
            } else undergroundWarnings.remove(id);
            if (vulnerable && outsideBorder(player.getLocation())) {
                long finalElapsedMillis = now - finalStormStartedAt;
                if (testMode) finalElapsedMillis = Math.round(finalElapsedMillis / testTimingScale());
                double damage = StormDamage.outsideHealthPerSecond(phase,
                        getConfig().getDouble("storm.outside-damage-hearts-per-second", 0.5),
                        outsideDamage,
                        getConfig().getDouble("storm.final.damage-hearts-per-second", 4.0),
                        getConfig().getDouble("storm.final.damage-increase-hearts-per-15-seconds", 0.5),
                        finalElapsedMillis);
                customDamage += damage * elapsedSeconds;
            }
            if (customDamage > 0) player.damage(customDamage);
        }
    }

    private boolean outsideBorder(Location loc) {
        double half = border.getSize() / 2.0 + border.getDamageBuffer();
        return Math.abs(loc.getX() - border.getCenter().getX()) > half
                || Math.abs(loc.getZ() - border.getCenter().getZ()) > half;
    }

    private boolean isStormWorld(Player player) { return player.getWorld() == arena.runtime(); }

    private void scheduleCleanup(long id) {
        Set<Long> warningTimes = new LinkedHashSet<>(List.of(
                scaledSeconds(30), scaledSeconds(10), scaledSeconds(5)));
        warningTimes.remove(0L);
        BukkitTask cleanupTask = Bukkit.getScheduler().runTaskTimer(this, () -> safeMatchRun(id, "cleanup timer", () -> {
            if (id != matchId || !isActiveGameplay()) return;
            cleanupElapsed++;
            int interval = Math.toIntExact(seconds("storm.cleanup.interval-seconds", 120));
            int remaining = interval - cleanupElapsed;
            if (warningTimes.contains((long) remaining))
                broadcast("&eTemporary blocks will be cleared in " + remaining + " seconds.");
            if (remaining <= 0) {
                cleanupElapsed = 0;
                cleanup.beginCleanup(complete -> broadcast(complete
                        ? "&eTemporary block cleanup completed."
                        : "&eTemporary block cleanup pass completed; unresolved blocks remain tracked."));
            }
        }), 20L, 20L);
        tasks.add(cleanupTask);
    }

    private void createBossBar() {
        removeBossBar();
        bossBar = Bukkit.createBossBar("ZoneWars", BarColor.BLUE, BarStyle.SOLID);
        active.stream().map(Bukkit::getPlayer).filter(Objects::nonNull).forEach(bossBar::addPlayer);
        bossBar.setVisible(true);
    }

    private void updateBossBar(String text, double progress) {
        if (bossBar == null) return;
        bossBar.setTitle("ZoneWars | " + text + " | " + active.size() + " players");
        bossBar.setProgress(Math.max(0.0, Math.min(1.0, progress)));
    }

    private void removeBossBar() {
        if (bossBar != null) { bossBar.removeAll(); bossBar = null; }
    }

    private void eliminate(Player player, String reason) {
        UUID id = player.getUniqueId();
        if (!active.contains(id) || !eliminated.add(id)) return;
        active.remove(id);
        if (bossBar != null) bossBar.removePlayer(player);
        player.sendMessage(color("&cYou were eliminated (" + reason + ")."));
        if (!survivorCheckScheduled) {
            survivorCheckScheduled = true;
            Bukkit.getScheduler().runTask(this, () -> {
                survivorCheckScheduled = false;
                if (phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING) return;
                if (active.size() == 1) finishMatch(active.iterator().next(), null);
                else if (active.isEmpty()) finishMatch(null, "No survivors.");
            });
        }
    }

    private void finishMatch(UUID winnerId, String reason) {
        if (phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING || phase == MatchPhase.WAITING) return;
        phase = MatchPhase.ENDING;
        cancelTasks();
        lethalWebSnapshots.clear();
        if (!endingAnnounced) {
            endingAnnounced = true;
            if (winnerId != null) {
                Player winner = Bukkit.getPlayer(winnerId);
                String name = winner == null ? Bukkit.getOfflinePlayer(winnerId).getName() : winner.getName();
                broadcast(getConfig().getString("messages.winner", "&6{winner} wins ZoneWars!")
                        .replace("{winner}", name == null ? "Unknown" : name));
                if (winner != null) winner.showTitle(Title.title(component("&6Victory!"), component("&eYou won ZoneWars.")));
            } else broadcast("&7ZoneWars ended in a draw. " + (reason == null ? "" : reason));
        }
        removeBossBar();
        BukkitTask reset = Bukkit.getScheduler().runTaskLater(this, () -> {
            for (UUID id : new HashSet<>(active)) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) returnToLobby(player);
            }
            for (UUID id : new HashSet<>(eliminated)) {
                Player player = Bukkit.getPlayer(id);
                if (player != null) returnToLobby(player);
            }
            active.clear(); eliminated.clear(); cleanup.clear(); loot.clear(); undergroundWarnings.clear();
                phase = MatchPhase.RESETTING;
                resetMatchWorld(Bukkit.getConsoleSender());
        }, seconds("queue.ending-seconds", 10) * 20L);
        tasks.add(reset);
    }

    private void resolveTimeout() {
        if (!isActiveGameplay()) return;
        double best = -1;
        UUID winner = null;
        boolean tie = false;
        for (UUID id : active) {
            Player player = Bukkit.getPlayer(id);
            if (player == null) continue;
            double score = player.getHealth() + player.getAbsorptionAmount();
            if (score > best + 0.01) { best = score; winner = id; tie = false; }
            else if (Math.abs(score - best) <= 0.01) tie = true;
        }
        finishMatch(tie ? null : winner, "Maximum match time reached.");
    }

    private void resetMatchWorld(CommandSender requester) {
        voteMenu.closeAll();
        phase = MatchPhase.RESETTING;
        ready = false;
        World current = arena.runtime();
        if (current != null) {
            for (Player player : new ArrayList<>(current.getPlayers())) {
                Location spawn = arena.lobbySpawn();
                if (spawn != null) authorizedTeleport(player, spawn);
            }
        }
        arena.resetFromTemplate(error -> {
            if (error != null) {
                getLogger().severe("Arena reset failed; queue remains locked: " + error);
                error.printStackTrace();
                requester.sendMessage("Arena reset failed; check the server log. Queue remains locked.");
                return;
            }
            phase = MatchPhase.WAITING;
            ready = true;
            voting.reset();
            matchRules = MatchVoting.Result.defaults();
            requester.sendMessage("ZoneWars runtime arena has been regenerated from the template.");
        });
    }

    private void clearPlayer(Player player) {
        player.closeInventory();
        player.setItemOnCursor(null);
        player.getInventory().clear();
        player.getInventory().setArmorContents(new ItemStack[4]);
        player.getInventory().setItemInOffHand(null);
        player.setExp(0); player.setLevel(0); player.setTotalExperience(0);
        player.setFireTicks(0); player.setFallDistance(0);
        player.setHealth(player.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        player.setFoodLevel(20); player.setSaturation(20);
        player.getActivePotionEffects().forEach(effect -> player.removePotionEffect(effect.getType()));
    }

    private void returnToLobby(Player player) {
        Location spawn = arena.lobbySpawn();
        if (spawn != null) authorizedTeleport(player, spawn);
        if (!playerStates.restore(player)) player.setGameMode(GameMode.SURVIVAL);
        giveLobbyItems(player);
    }

    private void giveLobbyItems(Player player) {
        if (player.getWorld() != arena.lobby()) return;
        removeLobbyToken(player, queueItem);
        removeLobbyToken(player, editorItem);
        placeLobbyItem(player, getConfig().getInt("lobby-items.kit-editor-slot", 9) - 1, editorItem());
        placeLobbyItem(player, getConfig().getInt("lobby-items.queue-slot", 5) - 1, queueItem());
    }

    private void removeLobbyToken(Player player, NamespacedKey key) {
        for (int slot = 0; slot < player.getInventory().getStorageContents().length; slot++)
            if (isToken(player.getInventory().getItem(slot), key)) player.getInventory().setItem(slot, null);
    }

    private void placeLobbyItem(Player player, int preferredSlot, ItemStack item) {
        ItemStack existing = player.getInventory().getItem(preferredSlot);
        if (existing == null || existing.getType().isAir()) {
            player.getInventory().setItem(preferredSlot, item);
            return;
        }
        int empty = player.getInventory().firstEmpty();
        if (empty >= 0) player.getInventory().setItem(empty, item);
        else getLogger().warning("No free inventory slot for a protected lobby item for " + player.getName());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void registerCitizensHook() {
        int configuredId = getConfig().getInt("citizens.queue-npc-id", -1);
        if (configuredId < 0 || getServer().getPluginManager().getPlugin("Citizens") == null) return;
        try {
            ClassLoader loader = getServer().getPluginManager().getPlugin("Citizens").getClass().getClassLoader();
            Class<?> rawEvent = Class.forName("net.citizensnpcs.api.event.NPCRightClickEvent", false, loader);
            Class<? extends org.bukkit.event.Event> eventClass = rawEvent.asSubclass(org.bukkit.event.Event.class);
            Listener listener = new Listener() {};
            getServer().getPluginManager().registerEvent(eventClass, listener, EventPriority.NORMAL,
                    (ignored, event) -> {
                        try {
                            Object npc = event.getClass().getMethod("getNPC").invoke(event);
                            int id = (Integer) npc.getClass().getMethod("getId").invoke(npc);
                            if (id != configuredId) return;
                            Player clicker = (Player) event.getClass().getMethod("getClicker").invoke(event);
                            if (clicker.getWorld() == arena.lobby()) toggleQueue(clicker);
                        } catch (ReflectiveOperationException ex) {
                            getLogger().warning("Citizens queue click could not be handled: " + ex.getMessage());
                        }
                    }, this, true);
            getLogger().info("Citizens queue interaction enabled for NPC " + configuredId + ".");
        } catch (ClassNotFoundException | ClassCastException ex) {
            getLogger().warning("Citizens is present but its public right-click event API could not be loaded: " + ex.getMessage());
        }
    }

    private void authorizedTeleport(Player player, Location destination) {
        if (destination == null) return;
        authorizedTeleports.add(player.getUniqueId());
        try { player.teleport(destination); }
        finally { authorizedTeleports.remove(player.getUniqueId()); }
    }

    private ItemStack queueItem() {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        var meta = item.getItemMeta();
        meta.displayName(component("&bZoneWars"));
        meta.getPersistentDataContainer().set(queueItem, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack editorItem() {
        ItemStack item = new ItemStack(Material.CRAFTING_TABLE);
        var meta = item.getItemMeta();
        meta.displayName(component("&aKit Editor"));
        meta.getPersistentDataContainer().set(editorItem, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isToken(ItemStack item, org.bukkit.NamespacedKey key) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private void safeMatchRun(long id, String context, Runnable action) {
        if (id != matchId || phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING) return;
        try {
            action.run();
        } catch (Throwable error) {
            failMatch(context, error);
        }
    }

    private void failMatch(String context, Throwable error) {
        if (phase == MatchPhase.WAITING || phase == MatchPhase.RESETTING || phase == MatchPhase.ENDING) return;
        getLogger().severe("Unrecoverable match error in " + context + " (match " + matchId + "); queue locked for recovery.");
        error.printStackTrace();
        phase = MatchPhase.RESETTING;
        ready = false;
        cancelTasks();
        removeBossBar();
        queue.clear();
        Set<UUID> participants = new HashSet<>(active);
        participants.addAll(eliminated);
        for (UUID id : participants) {
            Player player = Bukkit.getPlayer(id);
            if (player != null) returnToLobby(player);
        }
        World runtime = arena.runtime();
        if (runtime != null)
            for (Player player : new ArrayList<>(runtime.getPlayers())) returnToLobby(player);
        lethalWebSnapshots.clear();
        active.clear();
        eliminated.clear();
        cleanup.clear();
        loot.clear();
        arena.resetFromTemplate(resetError -> {
            if (resetError != null) {
                getLogger().severe("Automatic recovery after match failure did not complete; queue remains locked: " + resetError);
                resetError.printStackTrace();
                return;
            }
            phase = MatchPhase.WAITING;
            ready = true;
            voting.reset();
            matchRules = MatchVoting.Result.defaults();
            broadcast("&cZoneWars stopped safely after an internal error and the arena was reset.");
        });
    }

    private void cancelTasks() {
        tasks.forEach(BukkitTask::cancel);
        tasks.clear();
        countdownTask = null;
    }
    private void cancelCountdownTask() {
        if (countdownTask == null) return;
        countdownTask.cancel();
        tasks.remove(countdownTask);
        countdownTask = null;
    }
    private String color(String message) {
        return LegacyComponentSerializer.legacySection().serialize(component(message));
    }
    private Component component(String message) {
        return LegacyComponentSerializer.legacyAmpersand().deserialize(message);
    }
    private void broadcast(String message) { Bukkit.broadcast(component(message)); }
    private String message(String key, String fallback) {
        return color(getConfig().getString("messages.prefix", "") + getConfig().getString("messages." + key, fallback));
    }
    private Number number(Object value, Number fallback) { return value instanceof Number n ? n : fallback; }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (playerStates.contains(player.getUniqueId())) {
            returnToLobby(player);
            return;
        }
        if (active.contains(player.getUniqueId())) {
            returnToLobby(player);
        } else if (player.getWorld() == arena.lobby()) giveLobbyItems(player);
        else if (player.getWorld() == arena.runtime()) returnToLobby(player);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        lethalWebSnapshots.remove(player.getUniqueId());
        queue.remove(player.getUniqueId());
        voting.remove(player.getUniqueId());
        if (active.contains(player.getUniqueId())) eliminate(player, "disconnected");
        updateQueue();
    }

    @EventHandler(priority = EventPriority.HIGHEST) public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby()) {
            event.setCancelled(true);
            if (isToken(event.getItem(), queueItem)) toggleQueue(player);
            else if (isToken(event.getItem(), editorItem) && (phase == MatchPhase.WAITING || phase == MatchPhase.COUNTDOWN))
                editor.open(player);
            return;
        }
        if (player.getWorld() == arena.runtime() && isMatchPhaseLocked() && !isActive(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (event.getClickedBlock() != null && loot.isChest(event.getClickedBlock())) {
            event.setCancelled(true);
            if (isActive(player.getUniqueId()) && isActiveGameplay()) loot.open(player, event.getClickedBlock());
            return;
        }
        if (active.contains(player.getUniqueId())) {
            if (phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING) { event.setCancelled(true); return; }
            if (player.getWorld() != arena.runtime()) { event.setCancelled(true); return; }
            if (event.getClickedBlock() != null) {
                Material type = event.getClickedBlock().getType();
                if (type.name().contains("CRAFTING") || type.name().contains("ANVIL") || type.name().contains("ENCHANT")
                        || type.name().contains("BREWING") || type.name().contains("SMITHING") || type.name().contains("FURNACE")
                        || type.name().contains("TRADER") || type.name().contains("BEACON")) event.setCancelled(true);
            }
        }
    }

    @EventHandler public void onEntityInteract(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby() && isConfiguredQueueNpc(event.getRightClicked())) return;
        if (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId())
                || player.getWorld() == arena.runtime() && isMatchPhaseLocked())
            event.setCancelled(true);
    }

    @EventHandler public void onEntityInteractAt(PlayerInteractAtEntityEvent event) {
        onEntityInteract(event);
    }

    @EventHandler public void onArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        onEntityInteract(event);
    }

    private boolean isConfiguredQueueNpc(Entity entity) {
        int configuredId = getConfig().getInt("citizens.queue-npc-id", -1);
        org.bukkit.plugin.Plugin citizens = getServer().getPluginManager().getPlugin("Citizens");
        if (configuredId < 0 || citizens == null) return false;
        try {
            ClassLoader loader = citizens.getClass().getClassLoader();
            Class<?> api = Class.forName("net.citizensnpcs.api.CitizensAPI", false, loader);
            Object registry = api.getMethod("getNPCRegistry").invoke(null);
            Object npc = registry.getClass().getMethod("getNPC", Entity.class).invoke(registry, entity);
            return npc != null && (Integer) npc.getClass().getMethod("getId").invoke(npc) == configuredId;
        } catch (ReflectiveOperationException | ClassCastException ex) {
            getLogger().warning("Could not verify the configured Citizens queue NPC: " + ex.getMessage());
            return false;
        }
    }

    @EventHandler public void onDamage(EntityDamageEvent event) {
        if (event.getEntity().getWorld() == arena.lobby()) { event.setCancelled(true); return; }
        if (event.getEntity() instanceof Player outsider && outsider.getWorld() == arena.runtime()
                && isMatchPhaseLocked() && !isActive(outsider.getUniqueId())) { event.setCancelled(true); return; }
        if (!(event.getEntity() instanceof Player player)) return;
        if (active.contains(player.getUniqueId())) {
            if (phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING) { event.setCancelled(true); return; }
            if (!isStormWorld(player)) { event.setCancelled(true); return; }
            if (System.currentTimeMillis() - matchStartedAt < seconds("queue.grace-seconds", 10) * 1000) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShieldDisable(PlayerShieldDisableEvent event) {
        if (isActive(event.getPlayer().getUniqueId()) && isActiveGameplay() && matchRules.suppressShieldStun())
            event.setCancelled(true);
    }

    @EventHandler public void onCombust(EntityCombustEvent event) {
        if (event.getEntity() instanceof Player player && (player.getWorld() == arena.lobby()
                || active.contains(player.getUniqueId()) && System.currentTimeMillis() - matchStartedAt < seconds("queue.grace-seconds", 10) * 1000))
            event.setCancelled(true);
    }

    @EventHandler public void onProjectile(ProjectileLaunchEvent event) {
        if (!(event.getEntity().getShooter() instanceof Player player)) return;
        if (player.getWorld() == arena.lobby()) {
            event.setCancelled(true);
            return;
        }
        if (player.getWorld() == arena.runtime() && isMatchPhaseLocked()
                && !active.contains(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (!active.contains(player.getUniqueId())) return;
        if (!isActiveGameplay() || phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING
                || System.currentTimeMillis() - matchStartedAt < seconds("queue.grace-seconds", 10) * 1000) {
            event.setCancelled(true);
            return;
        }
        ItemStack projectileItem = event.getEntity() instanceof ThrownPotion potion ? potion.getItem()
                : event.getEntity() instanceof ThrownExpBottle bottle ? bottle.getItem() : null;
        if (projectileItem == null || !kit.isCanonical(projectileItem) && !loot.isLoot(projectileItem))
            event.setCancelled(true);
    }

    @EventHandler public void onPotionSplash(PotionSplashEvent event) {
        ProjectileSource source = event.getEntity().getShooter();
        if (source instanceof Player attacker && event.getEntity().getWorld() == arena.runtime()
                && isMatchPhaseLocked() && !active.contains(attacker.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (source instanceof Player attacker && active.contains(attacker.getUniqueId())
                && System.currentTimeMillis() - matchStartedAt < seconds("queue.grace-seconds", 10) * 1000)
            event.setCancelled(true);
        for (LivingEntity entity : event.getAffectedEntities()) {
            if (entity instanceof Player target && active.contains(target.getUniqueId())
                    && System.currentTimeMillis() - matchStartedAt < seconds("queue.grace-seconds", 10) * 1000)
                event.setIntensity(target, 0);
        }
    }

    @EventHandler public void onCloudApply(AreaEffectCloudApplyEvent event) {
        ProjectileSource source = event.getEntity().getSource();
        if (source instanceof Player attacker && event.getEntity().getWorld() == arena.runtime()
                && isMatchPhaseLocked() && !active.contains(attacker.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (source instanceof Player attacker && active.contains(attacker.getUniqueId())
                && System.currentTimeMillis() - matchStartedAt < seconds("queue.grace-seconds", 10) * 1000)
            event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST) public void onDeathLowest(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (player.getWorld() == arena.runtime() && active.contains(player.getUniqueId())) {
            Map<CleanupService.Key, Material> snapshot = lethalWebSnapshots.remove(player.getUniqueId());
            if (snapshot == null) snapshot = cleanup.snapshotWebArea(player.getLocation());
            cleanup.trackWeavingRegion(player.getLocation(), snapshot);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR) public void onPotentialLethalDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player) || !active.contains(player.getUniqueId())
                || player.getWorld() != arena.runtime()) return;
        if (event.isCancelled() || event.getFinalDamage() < player.getHealth() + player.getAbsorptionAmount()) {
            lethalWebSnapshots.remove(player.getUniqueId());
            return;
        }
        lethalWebSnapshots.put(player.getUniqueId(), cleanup.snapshotWebArea(player.getLocation()));
    }

    @EventHandler public void onDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (active.contains(player.getUniqueId())) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            eliminate(player, "died");
        } else if (player.getWorld() == arena.lobby()) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (eliminated.contains(player.getUniqueId()) || player.getWorld() == arena.lobby()) {
            Location spawn = arena.lobbySpawn();
            if (spawn != null) event.setRespawnLocation(spawn);
            Bukkit.getScheduler().runTask(this, () -> {
                returnToLobby(player);
            });
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST) public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        if (active.contains(player.getUniqueId()) && !authorizedTeleports.contains(player.getUniqueId())) event.setCancelled(true);
        if (!active.contains(player.getUniqueId()) && !authorizedTeleports.contains(player.getUniqueId()) && event.getTo() != null
                && event.getTo().getWorld() == arena.runtime()) event.setCancelled(true);
    }

    @EventHandler public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!authorizedTeleports.contains(player.getUniqueId()) && active.contains(player.getUniqueId())
                && event.getTo() != null && event.getTo().getWorld() != arena.runtime()) event.setCancelled(true);
        if (!active.contains(player.getUniqueId()) && !authorizedTeleports.contains(player.getUniqueId()) && event.getTo() != null
                && event.getTo().getWorld() == arena.runtime()) event.setCancelled(true);
    }

    @EventHandler public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        String command = event.getMessage().substring(1).split(" ")[0].toLowerCase(Locale.ROOT);
        Set<String> allowed = Set.of("queue", "stormadmin", "msg", "tell", "w", "whisper", "reply", "r", "ignore", "help");
        if (active.contains(player.getUniqueId()) && !allowed.contains(command))
            event.setCancelled(true);
    }

    @EventHandler public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby()) { event.setCancelled(true); return; }
        if (loot.isChest(event.getBlock())) { event.setCancelled(true); return; }
        if (player.getWorld() == arena.runtime() && isMatchPhaseLocked() && !isActive(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (active.contains(player.getUniqueId())) {
            if (!isStormWorld(player) || phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING
                    || event.getBlock().getState() instanceof org.bukkit.block.Container) { event.setCancelled(true); return; }
            cacheSurface(event.getBlock());
            event.setDropItems(false);
        }
    }

    @EventHandler public void onPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby()) { event.setCancelled(true); return; }
        if (player.getWorld() == arena.runtime() && isMatchPhaseLocked() && !isActive(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (active.contains(player.getUniqueId())) {
            if (!isStormWorld(player) || phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING
                    || !kit.isCanonical(event.getItemInHand())
                    || !(event.getBlockPlaced().getType() == Material.COBWEB || event.getBlockPlaced().getType().name().endsWith("_PLANKS"))) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTrackedTemporaryBlockPlace(BlockPlaceEvent event) {
        if (active.contains(event.getPlayer().getUniqueId()) && isStormWorld(event.getPlayer())) cleanup.onPlace(event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTrackedTemporaryBlockBreak(BlockBreakEvent event) {
        if (active.contains(event.getPlayer().getUniqueId()) && isStormWorld(event.getPlayer())) cleanup.onBreak(event);
    }

    @EventHandler public void onBucket(PlayerBucketEmptyEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby()
                || player.getWorld() == arena.runtime() && isMatchPhaseLocked() && !active.contains(player.getUniqueId())
                || active.contains(player.getUniqueId())
                && (!isActiveGameplay() || !kit.isWaterIdentity(event.getItemStack()))) {
            event.setCancelled(true); return;
        }
    }

    @EventHandler public void onFlow(BlockFromToEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTrackedWaterBucket(PlayerBucketEmptyEvent event) {
        Player player = event.getPlayer();
        if (active.contains(player.getUniqueId()) && isStormWorld(player)) {
            cleanup.onBucket(event);
            Bukkit.getScheduler().runTask(this, () -> {
                if (player.isOnline() && isActive(player.getUniqueId()) && isStormWorld(player))
                    kit.retagWaterContainers(player);
            });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTrackedWaterFlow(BlockFromToEvent event) {
        if (event.getBlock().getWorld() == arena.runtime()) cleanup.onFlow(event);
    }

    @EventHandler public void onBucketFill(PlayerBucketFillEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby()
                || player.getWorld() == arena.runtime() && isMatchPhaseLocked() && !active.contains(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (active.contains(player.getUniqueId())) {
            ItemStack held = event.getHand() == EquipmentSlot.OFF_HAND
                    ? player.getInventory().getItemInOffHand() : player.getInventory().getItemInMainHand();
            if (!isActiveGameplay() || !kit.isWaterIdentity(held) || !isStormWorld(player)) { event.setCancelled(true); return; }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTrackedWaterBucketFill(PlayerBucketFillEvent event) {
        Player player = event.getPlayer();
        if (!active.contains(player.getUniqueId()) || !isStormWorld(player)) return;
        cleanup.forget(event.getBlock());
        Bukkit.getScheduler().runTask(this, () -> kit.retagWaterContainers(player));
    }

    @EventHandler public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        Inventory top = event.getView().getTopInventory();
        if (voteMenu.isVoteMenu(top)) {
            voteMenu.handleClick(player, event);
            return;
        }
        if (editor.isEditor(top)) {
            event.setCancelled(true);
            if (player.getWorld() != arena.lobby()
                    || phase != MatchPhase.WAITING && phase != MatchPhase.COUNTDOWN) {
                Bukkit.getScheduler().runTask(this, () -> {
                    if (player.isOnline() && editor.isEditor(player.getOpenInventory().getTopInventory()))
                        player.closeInventory();
                });
                return;
            }
            if (event.getClick() == ClickType.LEFT && event.getAction() == InventoryAction.PICKUP_ALL
                    || event.getClick() == ClickType.LEFT && event.getAction() == InventoryAction.PLACE_ALL)
                editor.click(player, top, event.getRawSlot());
            return;
        }
        if (loot.owns(top)) {
            event.setCancelled(true);
            loot.click(player, top, event.getRawSlot(),
                    (event.getClick() == ClickType.LEFT || event.getClick() == ClickType.RIGHT)
                            && event.getCursor().getType().isAir());
            return;
        }
        if (player.getWorld() == arena.lobby()) { event.setCancelled(true); return; }
        if (!active.contains(player.getUniqueId())) return;
        if (phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING
                || event.getClickedInventory() != player.getInventory() || event.isShiftClick()
                || event.getClick() != ClickType.LEFT
                || event.getClick() == ClickType.NUMBER_KEY || event.getClick() == ClickType.SWAP_OFFHAND
                || event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
            event.setCancelled(true);
            return;
        }
        if (event.getCurrentItem() != null && !event.getCurrentItem().getType().isAir()
                && !kit.isCanonical(event.getCurrentItem()) && !loot.isLoot(event.getCurrentItem())) event.setCancelled(true);
        if (event.getCursor() != null && !event.getCursor().getType().isAir()
                && !kit.isCanonical(event.getCursor()) && !loot.isLoot(event.getCursor())) event.setCancelled(true);
    }

    @EventHandler public void onInventoryDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (voteMenu.isVoteMenu(event.getView().getTopInventory()) || editor.isEditor(event.getView().getTopInventory()) || loot.owns(event.getView().getTopInventory())
                || player.getWorld() == arena.lobby() || active.contains(player.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler public void onInventoryClose(InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player && editor.isEditor(event.getInventory())) editor.close(player, event.getInventory());
    }

    @EventHandler public void onDrop(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId())
                || player.getWorld() == arena.runtime() && isMatchPhaseLocked()) event.setCancelled(true);
    }

    @EventHandler public void onSwapHands(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId())
                || player.getWorld() == arena.runtime() && isMatchPhaseLocked()))
            event.setCancelled(true);
    }

    @EventHandler public void onCraft(CraftItemEvent event) {
        if (event.getWhoClicked() instanceof Player p && (p.getWorld() == arena.lobby() || active.contains(p.getUniqueId()))) event.setCancelled(true);
    }

    @EventHandler public void onEnchant(org.bukkit.event.enchantment.EnchantItemEvent event) {
        if (event.getEnchanter().getWorld() == arena.lobby() || active.contains(event.getEnchanter().getUniqueId())) event.setCancelled(true);
    }

    @EventHandler public void onAnvil(org.bukkit.event.inventory.PrepareAnvilEvent event) {
        if (event.getView().getPlayer() instanceof Player player
                && (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId()))) event.setResult(null);
    }

    @EventHandler public void onSmithing(org.bukkit.event.inventory.PrepareSmithingEvent event) {
        if (event.getView().getPlayer() instanceof Player player
                && (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId()))) event.setResult(null);
    }

    @EventHandler public void onBrew(org.bukkit.event.inventory.BrewEvent event) {
        if (event.getBlock().getWorld() == arena.lobby() || event.getBlock().getWorld() == arena.runtime()) event.setCancelled(true);
    }

    @EventHandler public void onFish(PlayerFishEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCreatureSpawn(CreatureSpawnEvent event) {
        if (MobSpawnPolicy.blocks(event.getEntity())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onEntitySpawn(EntitySpawnEvent event) {
        if (MobSpawnPolicy.blocks(event.getEntity())) event.setCancelled(true);
    }

    @EventHandler public void onRuntimeChunkLoad(ChunkLoadEvent event) {
        arena.cleanLoadedChunk(event.getChunk());
    }

    @EventHandler public void onWorldLoad(WorldLoadEvent event) {
        arena.enforceMobPolicy(event.getWorld());
    }

    @EventHandler public void onMobDeath(EntityDeathEvent event) {
        if (event.getEntity().getWorld() == arena.runtime()) {
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    @EventHandler public void onPrepareCraft(PrepareItemCraftEvent event) {
        if (event.getView().getPlayer() instanceof Player p && (p.getWorld() == arena.lobby() || active.contains(p.getUniqueId())))
            event.getInventory().setResult(null);
    }

    @EventHandler public void onConsume(PlayerItemConsumeEvent event) {
        Player player = event.getPlayer();
        if (player.getWorld() == arena.lobby() || active.contains(player.getUniqueId())
                && (!isActiveGameplay() || !kit.isCanonical(event.getItem()) && !loot.isLoot(event.getItem())))
            event.setCancelled(true);
    }

    @EventHandler public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        if (player.getWorld() == arena.lobby() && !editor.isEditor(event.getInventory())) {
            event.setCancelled(true);
            return;
        }
        if (player.getWorld() == arena.runtime() && isMatchPhaseLocked() && !isActive(player.getUniqueId())) {
            event.setCancelled(true);
            return;
        }
        if (active.contains(player.getUniqueId()) && (!isActiveGameplay() || !loot.owns(event.getInventory())
                && event.getInventory().getType() != InventoryType.CRAFTING
                && event.getInventory().getType() != InventoryType.PLAYER)) event.setCancelled(true);
    }

    @EventHandler public void onInventoryMove(InventoryMoveItemEvent event) {
        if (isRuntimeInventory(event.getSource()) || isRuntimeInventory(event.getDestination())
                || isLootInventory(event.getSource()) || isLootInventory(event.getDestination())) event.setCancelled(true);
    }

    @EventHandler public void onEntityDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player victim && victim.getWorld() == arena.lobby()) { event.setCancelled(true); return; }
        if (!(event.getEntity() instanceof Player victim) || !active.contains(victim.getUniqueId())) return;
        Player attacker = null;
        if (event.getDamager() instanceof Player p) attacker = p;
        else if (event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player p) attacker = p;
        if (attacker != null && !active.contains(attacker.getUniqueId())) { event.setCancelled(true); return; }
        long grace = seconds("queue.grace-seconds", 10) * 1000;
        if (System.currentTimeMillis() - matchStartedAt < grace
                || phase == MatchPhase.ENDING || phase == MatchPhase.RESETTING
                || attacker != null && active.contains(attacker.getUniqueId())
                && System.currentTimeMillis() - matchStartedAt < grace) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST) public void onBlockExplode(BlockExplodeEvent event) {
        event.blockList().removeIf(this::isProtectedArenaBlock);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTrackedBlockExplosion(BlockExplodeEvent event) {
        event.blockList().forEach(cleanup::forget);
    }

    @EventHandler public void onBlockPhysics(BlockPhysicsEvent event) {
        cleanup.onPhysics(event.getBlock());
    }

    @EventHandler public void onBlockSpread(BlockSpreadEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }

    @EventHandler public void onBlockGrow(BlockGrowEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }

    @EventHandler public void onBlockForm(BlockFormEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }

    @EventHandler public void onBlockFade(BlockFadeEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }

    @EventHandler public void onBlockIgnite(BlockIgniteEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }

    @EventHandler public void onBlockBurn(BlockBurnEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }

    @EventHandler public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (event.getBlock().getWorld() == arena.lobby()) event.setCancelled(true);
    }
    @EventHandler(priority = EventPriority.HIGHEST) public void onEntityExplode(EntityExplodeEvent event) {
        event.blockList().removeIf(this::isProtectedArenaBlock);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true) public void onTrackedEntityExplosion(EntityExplodeEvent event) {
        event.blockList().forEach(cleanup::forget);
    }
    @EventHandler public void onPistonExtend(BlockPistonExtendEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isProtectedArenaBlock)) event.setCancelled(true);
    }
    @EventHandler public void onPistonRetract(BlockPistonRetractEvent event) {
        if (event.getBlocks().stream().anyMatch(this::isProtectedArenaBlock)) event.setCancelled(true);
    }

    private boolean isProtectedArenaBlock(Block block) { return block.getWorld() == arena.lobby() || loot.isChest(block); }

    private boolean isLootInventory(Inventory inventory) {
        Location location = inventory.getLocation();
        return location != null && location.getWorld() == arena.runtime()
                && loot.isChest(location.getBlock());
    }

    private boolean isRuntimeInventory(Inventory inventory) {
        Location location = inventory.getLocation();
        if (location != null) return location.getWorld() == arena.runtime();
        InventoryHolder holder = inventory.getHolder(false);
        return holder instanceof Entity entity && entity.getWorld() == arena.runtime();
    }

    private void cacheSurface(Block block) {
        int x = block.getX(), z = block.getZ();
        surfaceCache.putIfAbsent(x + ":" + z, block.getWorld().getHighestBlockYAt(x, z));
    }

    @EventHandler public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        if (event.getFrom() == arena.lobby()) {
            queue.remove(player.getUniqueId());
            updateQueue();
        }
        if (player.getWorld() == arena.lobby()) giveLobbyItems(player);
    }
}
