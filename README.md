# ZoneWars

Solo ZoneWars minigame plugin for Java 21 and Paper/Purpur 1.21.x. The Maven dependency is specifically `paper-api:1.21.11-R0.1-SNAPSHOT`; this folder was compiled with Maven against that API. No NMS or required third-party plugin dependency is used. Citizens support is optional and accessed only when Citizens is installed.

## Build and install

1. Install a Java 21 runtime and Maven 3.9+.
2. From this folder, run `mvn clean package`.
3. Copy `target/ZoneWars.jar` into the server's `plugins` directory.
4. Start once to create `plugins/ZoneWars/config.yml`, then stop the server and configure the worlds, arena bounds, spawns, and loot chests. The bundled empty chest list intentionally fails startup validation until you add 8–12 positions.
5. Keep an immutable, stopped template world folder named by `worlds.template` beside the server's other world folders. The plugin stages a copy and replaces `worlds.runtime` at startup, after matches, and on an idle admin reset. Do not edit the template while the plugin is using it.
6. Start the server again. The queue stays locked if the template cannot be copied or the runtime cannot be loaded.

The configured lobby is loaded or created by Bukkit. Set `server.properties` `level-name` to the lobby world, not the template: Paper may refuse to unload its primary world, and runtime regeneration requires the template not to be loaded. The template must already exist and contain a valid `level.dat`. Use three distinct world folder names. Never point `worlds.template` at a live world or `worlds.runtime` at the lobby/template. The runtime world is not the template; players only enter the regenerated runtime.

## Arena setup

* Set `arena.bounds.min` / `max` to the permitted inclusive X/Y/Z arena coordinates. Keep the entire maximum expansion square (initial diameter plus all increments) inside those limits. The defaults describe a 320×320 area centered on 0,0.
* Place at least eight single-block chests in the template. List 8–12 unique coordinates under `arena.loot-chests`; double chests are rejected. The plugin validates the actual copied runtime blocks before a match starts. No coordinates are supplied by default because chest locations depend on the arena.
* Prefer configuring eight safe `arena.spawns` positions (at least one per expected player) in the form `- { x: 10.5, y: 65, z: -4.5 }`. The plugin checks safe floor, feet/head clearance, bounds, and separation. If the list is short or empty, it searches only already-loaded chunks, within the configured initial border and bounded attempt count; add configured points rather than expecting the whole arena to be force-loaded.
* Put the arena surface/template and all chest blocks inside the permitted arena bounds. Configure the lobby spawn in the lobby world's normal Bukkit spawn setting.
* `lobby-items` uses human inventory numbering, 1–36. The editor and queue item must use different slots.
* While the server is ready and fully idle, stand at a safe position in the runtime arena and use `/stormadmin arena addspawn` to append it. Look at an existing single chest and use `/stormadmin arena addchest` to append that position; the same chest must exist in the immutable template because runtime resets copy from it. Use `/stormadmin arena list` to inspect saved coordinates. Commands save the current plugin config immediately and refuse edits during a match or while anyone is queued.

## Commands and permissions

| Command | Permission | Purpose |
|---|---|---|
| `/queue` | `stormroyale.queue` (default: true) | Join or leave the solo queue; also toggled by the protected Nether Star |
| `/queue vote` | `stormroyale.queue` | Reopen the vote while it is active during countdown |
| `/stormadmin status` | `stormroyale.admin` (default: op) | Show phase, queue, active players, runtime match ID, and readiness |
| `/stormadmin reload` | `stormroyale.admin` | Reload validated configuration while idle only |
| `/stormadmin reset` | `stormroyale.admin` | Regenerate runtime from template while idle only |
| `/stormadmin testmode on\|off` | `stormroyale.admin.testmode` (default: op) | Toggle accelerated test matches while fully idle |
| `/stormadmin arena addspawn` | `stormroyale.admin` | Record your current safe runtime-arena position as a spawn |
| `/stormadmin arena addchest` | `stormroyale.admin` | Record the single chest you are looking at as a loot chest |
| `/stormadmin arena list` | `stormroyale.admin` | List configured spawn and loot-chest coordinates |

Lobby uses a protected Crafting Table for the kit editor (slot 9 by default) and a protected Nether Star named ZoneWars for queue toggle (slot 5). The kit editor persists only UUID-keyed slot arrangements in `plugins/ZoneWars/kit-layouts.yml`; item identities, metadata, counts, armor, and external inventory contents are not editable through it.

### Match rule vote

Players queue normally without opening the vote. When the minimum queue size is reached and the match-found countdown begins, the protected vote GUI opens for all queued players; anyone joining during that countdown gets it too. Players independently choose whether the match has shields and whether vanilla axe-induced shield stun is enabled. `/queue vote` reopens the GUI only while voting is active during countdown. Each queued UUID has one changeable vote per choice.

The existing queue countdown is also the vote timer, including its shortened five-second countdown when the queue reaches capacity. The round starts at countdown expiry, or immediately once every currently queued participant has voted in both polls, whichever is first. A queue drop below minimum cancels the countdown, closes the vote, and resets that ballot; the next match-found countdown opens a fresh ballot. At timer expiry, missing votes use the deterministic defaults: ties/no votes mean no shields and vanilla shield stun. Disconnects and unqueueing stop counting immediately.

Each participant receives one shield in the offhand before the canonical kit is distributed when shields win; shields are not part of the 36-slot Kit Editor layout. Shield-stun votes only suppress Paper's `PlayerShieldDisableEvent` when shields are enabled and the OFF choice wins. The GUI cancels inventory clicks and drags; command, click, and GUI behavior still needs real-client multiplayer verification.

### Optional Citizens

Install Citizens separately, create the NPC as usual, and set `citizens.queue-npc-id` to its numeric ID. `-1` disables the integration. Right-clicking that NPC in the lobby toggles the queue. ZoneWars remains usable without Citizens.

## Configuration overview

`config.yml` documents the supported settings inline:

* Match minimum/maximum and countdown/grace/ending/timeout.
* Test-mode countdown and match-phase timing scale.
* Lobby/template/runtime world names, arena bounds, border center/diameter, vertical limits, and spawn search limits.
* Fixed canonical kit wood type and weighted bonus potion choices / per-match player acquisition cap.
* Expansion sequence, shrinking phases, moving waypoints, final storm, cleanup cadence/batching, and damage rates.

Canonical kit contents are intentionally fixed: four precisely enchanted diamond armor pieces (no Thorns), Netherite Sharpness V sword and axe, Silk Touch diamond pickaxe, 64 cobwebs, one 64-log oak stack, two water buckets, 128 golden apples, one 64-bottle XP stack, five splash Swiftness, five splash Strong Strength, five splash Fire Resistance, four splash Strong Healing, and four splash Potions of Weaving. Golden carrots are not included. Potions are separate non-stackable vanilla potion items. Armor is equipped in armor slots. Potion types use Bukkit's vanilla base potion definitions; no synthetic duration/amplifier values are added.

## Runtime behavior and recovery

The plugin has a single global match state machine. Queue/countdown share one gate; every match receives a new runtime ID. World operations and Bukkit callbacks stay on the main thread; only the folder copy runs asynchronously, with completion returned to the main thread. A durable reset marker is written before a match can mutate runtime state. On startup, the runtime is regenerated from the template instead of resuming a match. World-folder paths are restricted to safe single names, symbolic links are rejected, and staging/backup copies are held in the plugin's own data folder (including a cross-volume copy fallback) to avoid colliding with other worlds. Failed recovery leaves the queue locked and reports the exception to the server log. Player inventory and status snapshots are also persisted by UUID in `plugins/ZoneWars/player-states.yml` before match preparation, so restart recovery does not discard queued players' prior state.

Mob spawning is disabled globally in every currently loaded and subsequently loaded world. The plugin turns off the natural mob-spawning gamerule, cancels Bukkit mob/creature spawn events regardless of spawn cause, and removes existing mobs from loaded worlds and chunks. Players and non-mob entities such as dropped items and projectiles are not affected by this policy; runtime arena cleanup retains its existing transient-item behavior.

The native square WorldBorder is centered and sized inside configured bounds; native damage is disabled in favor of one custom outside/vertical damage controller. Outside and underground penalties are combined into one damage call per player per tick; Paper's armor/resistance/absorption response has not been live-verified on a server. The plugin schedules timed expansion/shrink transitions and time-interpolated moving centers. Temporary cleanup tracks permitted player cobwebs/planks and player-originated water/flows; it does not clear terrain, natural water, or unregistered structures. Water connected to untracked natural water is conservatively retained and retried rather than risking removal of natural water. Loot chests contain only Splash Potions of Strength, Speed, Health and Weaving, plus small 8-16 stack rolls of oak logs. Chest loot is weighted through `loot.potions`, presented through an atomic plugin-owned GUI, and not physical chest inventory access.

Lobby and match restrictions cover player inventories, damage, portals/teleports, commands, item movement, block interaction, containers, and relevant world/block changes. Ordinary chat remains available. Queue members who disconnect are removed; active disconnects and deaths eliminate the player, with one winner or a draw. Rejoin does not return eliminated players to the match.

## Admin test mode

`/stormadmin testmode on|off` is a runtime plugin toggle, requires `stormroyale.admin.testmode`, and is permitted only while the plugin is ready, in `WAITING`, with an empty queue, no active match, and no reset/countdown in progress. It defaults OFF on every server start and never changes Minecraft authentication, `online-mode`, or `server.properties`. `/stormadmin status` reports whether it is enabled. While enabled, the configured queue minimum is overridden to one player; queue membership still uses the normal `stormroyale.queue` permission, not the test-mode admin permission. Switching it off while idle immediately restores production queue rules and timings.

`test-mode.queue-countdown-seconds` defaults to 5 and must be at least 5. `test-mode.phase-timing-scale` defaults to 0.1 (10%) and is validated from 0.05 through 1.0. This scales storm expansion/shrink/final timings, moving-storm travel, grace periods, cleanup cadence, vertical warnings, final-storm escalation, match timeout, and ending delay while preserving the same match lifecycle, kit, arena validation, voting, cleanup, and reset systems. Production values are used unchanged while test mode is OFF.

## Test clients

The plugin does not fabricate players or launch external processes. `tools/bots` is a separate Mineflayer harness that connects protocol clients to localhost only; each client automatically issues `/queue` and stays idle without movement/combat AI while Paper treats it as an ordinary player. It can exercise the accelerated test lifecycle, but it does not vote automatically. Bots use offline protocol authentication, so run them only against a disposable, isolated test server bound to `127.0.0.1` with `online-mode=false`; never expose such a server. After the arena has validated and `/stormadmin status` reports `ready=true`, run `/stormadmin testmode on` from the server console, then in `tools/bots` run `npm install` once and `npm start -- --port 25585 --count 2`. The bots receive `stormroyale.queue` by its default permission. Do not expect this harness to connect to an `online-mode=true` server; real authenticated clients are required there. The test-mode toggle itself does not bypass or alter authentication.

## Verification actually performed

* `mvn clean package` — passed using Java `21.0.13` / Maven `3.10.0`, compiling against `io.papermc.paper:paper-api:1.21.11-R0.1-SNAPSHOT`.
* Seventeen JUnit tests passed: five config-validation/resource cases, three kit-layout cases, storm damage-rate cases, five match-voting cases, and three test-mode rules cases.
* Compilation with `-Xlint:deprecation` completed without Paper API deprecation diagnostics.
* The successful build produces `target/ZoneWars.jar`.
* A localhost-only Paper `1.21.11-133` server (`1.21.11@55000b1`, API `1.21.11-R0.1-SNAPSHOT`) loaded and enabled ZoneWars, generated the runtime arena from a test template, and reported `ready=true`.
* A two-client Mineflayer smoke test verified queue/countdown, match start, both players' canonical kit item counts, death elimination, winner broadcast, and return to `WAITING` with the arena regenerated. It used a test-only config with shortened timings and offline protocol clients on loopback; no cracked or logged-in Minecraft account was used. The temporary server was stopped after testing.

The only live gameplay coverage was this two-client smoke run, which predates the match-voting and test-mode changes. It did not test the vote GUI with a real Minecraft client, loot-chest claims/limits or exploit attempts, full storm phase/movement behavior, cleanup and natural-water safety, Weaving, combat mitigation, potion durations/use, Citizens, disconnect races, crash recovery, repeated matches, or the full acceptance matrix. In particular, vanilla Weaving web creation with `MOB_GRIEFING=false`, actual storm damage mitigation semantics, and real server-side potion durations should be checked on the exact deployment server before production. Compiling against a Paper API or passing the smoke test is not evidence those behaviors work.

## Limitations

* Runtime arena generation is a complete template-folder replacement; the server must have enough disk space for template, staging, backup, and runtime copies. Keep the server stopped during external template edits.
* Startup regeneration requires the template folder and valid world data to be present; an absent or invalid template intentionally keeps queue access disabled.
* Loot requires 8–12 prebuilt single chests and enough safe spawn positions for the configured queue size. Match start aborts safely when these validations fail.
* The chosen floor/spawn safety check is deliberately conservative; it does not guarantee every possible terrain hazard or test every custom block/plugin interaction.
* Victory currently announces through chat and a title; configurable victory sounds/particles and per-waypoint announcement effects are not implemented. The moving storm announces its start but not each waypoint, and the boss bar is a status display rather than a border-percentage indicator.
* There is no in-match admin force-recovery command. Automatic recovery failures log the exception and keep the queue locked; `/stormadmin reset` remains idle-only.
* Optional integrations other than Citizens are not provided. Other plugins that bypass Bukkit events or directly alter player/world state are outside the protection boundary.
