# StormRoyale / ZoneWars Project Handoff

## Evidence policy

This document distinguishes **verified facts** from **reported or unverified facts**.

- **Verified** means read from actual workspace files, Maven Surefire reports, JAR SHA-256 hashes, server files, or server logs during this handoff.
- **Reported** means stated by earlier sessions but not independently proven by this handoff.
- **Unknown** means no evidence was found.
- Do not treat chat summaries or prior specs as source evidence.

## 1. Overview

This repository/project is a solo, lobby-to-arena Minecraft Java minigame plugin for Paper 1.21.11. The core runtime package and permissions remain `com.stormroyale` and `stormroyale.*`; only the visible branding has later been changed to **ZoneWars** in one build.

The plugin creates and uses three configured worlds:

- lobby: normal player waiting area
- template: immutable arena copy source
- runtime: generated arena copy used for matches

Primary workspace:

- `C:\Users\shiwe\StormRoyale`
- folder-backed project; no `.git` directory or Git metadata was found
- no README file was found in the project root
- the workspace contains Java sources, Maven resources/tests, `target`, and `tools/bots`

Integrated feature build:

- `C:\Users\shiwe\.copilot\session-state\06d59d5b-110d-45bf-97b4-4d12514add2f\files\StormRoyale-isolated`
- contains the integrated kit, queue-item, mob-policy, and layout changes
- JAR: `C:\Users\shiwe\.copilot\session-state\06d59d5b-110d-45bf-97b4-4d12514add2f\files\StormRoyale-isolated\target\StormRoyale.jar`

Renamed ZoneWars build:

- `C:\Users\shiwe\.copilot\session-state\3a7bc443-e49c-4c94-bf1b-c41b981ffa2d\files\ZoneWars-work`
- JAR: `C:\Users\shiwe\.copilot\session-state\3a7bc443-e49c-4c94-bf1b-c41b981ffa2d\files\ZoneWars-work\target\ZoneWars.jar`
- plugin.yml name is `ZoneWars`; Java main class and command/permission names remain StormRoyale names

Test server:

- `C:\Users\shiwe\StormRoyaleTestServer`
- server JAR: `C:\Users\shiwe\StormRoyaleTestServer\paper-1.21.11-133.jar`
- installed plugin: `C:\Users\shiwe\StormRoyaleTestServer\plugins\ZoneWars.jar`
- old backup: `C:\Users\shiwe\StormRoyaleTestServer\StormRoyale-before-ZoneWars.jar`
- server is currently stopped; current `server.properties` has `enable-rcon=false`

## 2. State discrepancies and provenance

### Primary workspace vs integrated build

The primary workspace is **not** the complete integrated build.

Verified differences:

- primary Java test sources: 19 tests across 5 suites
- integrated build test sources: 22 tests across 7 suites
- primary source lacks `KitRules.java`, `QueueItemBehavior.java`, and their tests
- primary `KitService.java` has four 64-Bottle XP stacks, eight Strong Healing splashes, and one drinkable Weaving potion
- integrated `KitRules.java` defines one 64-Bottle XP stack, three Strong Healing splashes, five Splash Weaving potions, and one drinkable Weaving potion
- primary lobby item defaults are editor slot 7 and queue slot 8
- integrated and branded sources default to editor slot 9 and queue slot 5
- primary JAR SHA-256: `77A58280934559B421B98D555E7A921F9E7EF4D3EB76155A76E3F0881E0562DC`
- integrated JAR SHA-256: `A6936BBF2E9C5399EDC6C05797B92462D27E30CA940FCD53F64274CE49F5CE7D`

### Integrated build vs renamed build

The integrated build and renamed build share the StormRoyale Java implementation, but they are not byte-identities.

Verified:

- integrated JAR SHA-256: `A6936BBF2E9C5399EDC6C05797B92462D27E30CA940FCD53F64274CE49F5CE7D`
- ZoneWars JAR SHA-256: `E5CB72661EFE64216390188BA5D3FDE2E66E079E3CA4D89B96E3E71E3973B26B`
- installed test-server JAR exactly matches the renamed ZoneWars JAR hash
- old test-server backup `StormRoyale-before-ZoneWars.jar` exactly matches the integrated JAR hash
- branded source reports 23 passing tests
- the branded source is the best current artifact for ZoneWars deployment

There is no Git repository in any of the three source roots, so commit hashes and source provenance cannot be established by Git history.

### Installed server data

Verified server files:

- `C:\Users\shiwe\StormRoyaleTestServer\plugins\ZoneWars.jar`
- `C:\Users\shiwe\StormRoyaleTestServer\plugins\ZoneWars\config.yml`
- `C:\Users\shiwe\StormRoyaleTestServer\plugins\ZoneWars\player-states.yml`
- `C:\Users\shiwe\StormRoyaleTestServer\plugins\StormRoyale\config.yml`
- `C:\Users\shiwe\StormRoyaleTestServer\plugins\StormRoyale\player-states.yml`
- `C:\Users\shiwe\StormRoyaleTestServer\StormRoyale-before-ZoneWars.jar`
- `C:\Users\shiwe\StormRoyaleTestServer\StormRoyale-before-integrated.jar`
- `C:\Users\shiwe\StormRoyaleTestServer\StormRoyale-updated.jar`

The installed `plugins\ZoneWars\config.yml` is mixed-brand state:

- lobby items are editor 9 and queue 5
- prefix is `&8[&bZoneWars&8] `
- winner text is still `Storm Royale` in that installed copy

This differs from the branded source `config.yml`, whose winner text is `winner wins ZoneWars!`.

## 3. Gameplay and system behavior

### Lobby and queue

The primary plugin provides `/queue` and `/stormadmin`.

Verified behavior in primary and integrated source:

- queue joins/leaves the match queue
- minimum 2, maximum 8 players in default config
- configured countdown is 30 seconds
- full queue shortens countdown to 5 seconds
- countdown can start immediately only after every queued player votes in both polls
- insufficient players cancel a countdown
- lobby items are configurable
- kit editor is available while waiting/countdown
- queue item toggles queue membership
- in the integrated build, a queued player's queue item reopens the vote GUI during countdown instead of toggling out
- in the primary build, queue-item behavior is not explicitly integrated

Integrated lobby item slots:

- kit editor: human slot 9 -> zero-based inventory slot 8
- queue: human slot 5 -> zero-based inventory slot 4

Primary lobby item slots:

- kit editor: human slot 7 -> zero-based slot 6
- queue: human slot 8 -> zero-based slot 7

### Voting

The match voting system has two independent polls:

- shields enabled
- shield stun enabled

Resolution rules verified by unit tests:

- majority decides each poll among currently queued eligible players
- a tie for shields enables no shields
- a tie for shield stun enables vanilla stun
- missing votes retain defaults
- all queued players must vote both polls for early match start
- changing a vote is allowed until lock
- disconnection or leaving queue removes that player's vote from calculations

Vote GUI slots are fixed inside `MatchVoteMenu`:

- shield-stun yes: 10
- shield-stun no: 12
- shields yes: 14
- shields no: 16
- summary: 22

### Match lifecycle

`MatchPhase` enum:

- `WAITING`
- `COUNTDOWN`
- `STARTING`
- `EXPANDING`
- `SHRINKING_STORM`
- `MOVING_STORM`
- `FINAL_STORM`
- `ENDING`
- `RESETTING`

The plugin captures and restores player state, grants the match kit, chooses a match result, restores lobby state, and resets the runtime arena from template.

The source includes initial/reset recovery logic and a pending reset marker. Crash recovery behavior is **unverified** by runtime acceptance tests.

### Arena and storm

Default arena:

- bounds x/z -160 to 160
- y 0 to 255
- world border center 0,0
- initial diameter 128
- vertical gameplay minimum y=1
- maximum y=255
- underground depth limit 48
- underground warning 8 seconds
- minimum spawn separation 12
- 500 spawn-search attempts

Shrink phases:

| Phase | Wait | Diameter | Duration | Damage |
|---|---:|---:|---:|---:|
| 1 | 90 s | 240 | 60 s | 0.5 hearts/s |
| 2 | 90 s | 160 | 60 s | 1.0 hearts/s |
| 3 | 75 s | 96 | 45 s | 1.5 hearts/s |
| 4 | 60 s | 48 | 40 s | 2.0 hearts/s |
| 5 | 45 s | 32 | 30 s | 3.0 hearts/s |

Other default storm settings:

- expansion increment 24
- expansion interval 120 seconds
- expansion transition 12 seconds
- maximum expansions 8
- grace before shrink 10 seconds
- moving speed 2 blocks/second
- 3 moving rotations
- waypoint distance 16-32 blocks
- final diameter 4
- final duration 60 seconds
- final damage 4 hearts/second
- final escalation 0.5 hearts/15 seconds
- outside damage 0.5 hearts/second
- underground damage 1.0 heart/second
- border damage buffer 0
- cleanup interval 120 seconds
- cleanup batch size 64

Test server state adds 8 safe spawns and 8 loot chests. The source bundled config has no spawn or chest coordinates; the test-server installed config supplies them.

Test mode:

- countdown 5 seconds
- phase timing scale 0.1 (10%)
- allowed scale range is 5%-100%
- test mode does not persist across restarts or change authentication

### Kit

Primary workspace kit:

- Netherite sword, Sharpness 5, Fire Aspect 2, Sweeping Edge 3, Unbreaking 3, Mending
- Netherite axe, Sharpness 5, Efficiency 5, Unbreaking 3, Mending
- 64 cobwebs
- 64 configured wood blocks
- 2 water buckets
- 64 golden carrots
- 2 64-stack golden apple identities
- diamond pickaxe, Efficiency 5, Unbreaking 3, Mending, Silk Touch
- four 64-stack XP bottles
- 3 splash Swiftness
- 3 splash Strong Strength
- 3 splash Fire Resistance
- 8 splash Strong Healing
- 1 drinkable Weaving
- armor: diamond Protection 4 helmet/chest, with the source-defined enchantments

Integrated/brand kit rules:

- one 64-stack XP bottle identity
- exactly 3 splash Strong Healing
- exactly 5 splash Weaving
- one drinkable Weaving potion

The integrated build stores canonical consumables in `KitRules.java` and still uses `KitService.java` for the other kit items.

### Loot

Default loot:

- 8-12 chest positions required
- maximum 3 potions per player
- duplicate effects disabled
- potion weights:
  - Slow Falling 35
  - Leaping 35
  - Weakness 15
  - Slowness 10
  - Turtle Master 5
- each chest gets 1-2 generated effects
- loot GUI is 9 slots
- loot can be acquired only during active gameplay
- chest inventory and player inventory interactions are checked

Loot exploits and full loot behavior are unverified.

### Mob policy

`MobSpawnPolicy` blocks all Bukkit `Mob` entities and all entity types whose entity class implements `Mob`.

Source event handlers block:

- creature spawns
- entity spawns
- mob death drops/XP in the runtime world
- world-load mobs by enforcing policy

The server boot log verified RCON summons were denied in:

- overworld/lobby
- Nether
- End
- runtime arena

## 4. Actual config values

### Source root defaults

The primary bundled `config.yml` has:

- lobby item editor 7
- queue item 8
- Citizens queue NPC -1
- queue 2-8 players
- countdown 30
- grace 10
- ending 10
- max match 1800
- test countdown 5
- test scale 0.1
- wood OAK_PLANKS
- loot limit 3
- duplicate effects false
- all arena and storm values listed above
- no configured spawns
- no configured loot chests
- messages prefix StormRoyale

### Integrated source defaults

The integrated source config differs in:

- kit editor 9
- queue 5
- integrated kit rule counts

The rest of the displayed arena, queue, loot, and storm values match the primary config.

### Renamed ZoneWars source defaults

The branded source config has:

- kit editor 9
- queue 5
- prefix `ZoneWars`
- winner `winner wins ZoneWars!`
- `plugin.yml` name `ZoneWars`
- Java main class remains `com.stormroyale.StormRoyalePlugin`
- command names remain `queue` and `stormadmin`
- permissions remain `stormroyale.*`

### Test-server installed config

The installed server config supplies:

- 8 spawn coordinates around the arena
- 8 loot chest coordinates
- lobby item slots 9 and 5
- prefix `ZoneWars`
- winner text `Storm Royale`
- server port 25585
- server IP 127.0.0.1
- offline mode true
- RCON currently disabled
- MOTD `ZoneWars Local Test Server`

## 5. Architecture and exact class/method paths

### Entry point

- `C:\Users\shiwe\StormRoyale\src\main\java\com\stormroyale\StormRoyalePlugin.java`
- `StormRoyalePlugin.onEnable()`
- `StormRoyalePlugin.onDisable()`
- `StormRoyalePlugin.onCommand(...)`
- `StormRoyalePlugin.toggleQueue(...)`
- `StormRoyalePlugin.updateQueue(...)`
- `StormRoyalePlugin.scheduleCountdown(...)`
- `StormRoyalePlugin.startMatch(...)`
- `StormRoyalePlugin.giveLobbyItems(...)`
- `StormRoyalePlugin.queueItem(...)`
- `StormRoyalePlugin.editorItem(...)`
- Bukkit event handlers are in the same class

The integrated and branded versions replace the primary source at the same relative path.

### Arena

- `C:\Users\shiwe\StormRoyale\src\main\java\com\stormroyale\ArenaService.java`
- responsibilities include world loading, template cloning, runtime reset, world border, spawn search, mob policy, and protected block cleanup

### Kit/editor/layout

- `KitService.java`: canonical kit and kit delivery
- `KitEditor.java`: 54-slot editor GUI and layout validation
- `PlayerLayouts.java`: persistent layout storage
- `LayoutRules.java`: unique inventory slot validation
- integrated `KitRules.java`: consumable canonical counts
- integrated `QueueItemBehavior.java`: countdown queue-item behavior

### Voting

- `MatchVoting.java`: independent poll state and resolution
- `MatchVoteMenu.java`: GUI display and vote clicks

### Loot

- `LootService.java`: chest discovery, chest GUI, loot limits, duplicate-effect handling

### Cleanup and damage

- `CleanupService.java`: water and cobweb cleanup tracking
- `StormDamage.java`: outside, underground, phase, and final damage calculations
- `ConfigurationCheck.java`: startup/reload config validation
- `TestModeRules.java`: test-mode player and timing rules
- `PlayerStateStore.java`: persistent player inventory/state snapshot and restore
- `MobSpawnPolicy.java`: global mob blocking policy

### Tests

Primary:

- `C:\Users\shiwe\StormRoyale\src\test\java\com\stormroyale\ConfigResourceTest.java`
- `LayoutRulesTest.java`
- `MatchVotingTest.java`
- `MobSpawnPolicyTest.java`
- `TestModeRulesTest.java`

Integrated additional suites:

- `C:\Users\shiwe\.copilot\session-state\06d59d5b-110d-45bf-97b4-4d12514add2f\files\StormRoyale-isolated\src\test\java\com\stormroyale\KitRulesTest.java`
- `QueueItemBehaviorTest.java`

Branded build also has a plugin metadata/config branding assertion.

## 6. Feature status

### Verified by source/tests

- 19 primary Maven tests pass
- 22 integrated Maven tests pass
- 23 branded Maven tests pass
- config parsing and 5-phase shrink config
- layout uniqueness
- voting resolution and early completion
- global mob policy unit tests
- test-mode timing rules
- integrated kit counts
- integrated queue-item behavior
- branded plugin metadata and lobby slots

### Verified by server boot log

- Paper 1.21.11 build 133 booted
- ZoneWars 1.0.0 loaded and enabled
- runtime arena generated from template
- plugin stopped cleanly
- zombie spawns were denied in overworld/lobby, Nether, End, and runtime arena

### Implemented in source, unverified as multiplayer acceptance

- complete countdown and match start
- GUI vote behavior
- kit editor persistence
- lobby inventory items
- player state capture/restore
- storm phases
- moving/final storm
- loot chest acquisition
- cleanup and restoration
- crash recovery
- real voting and GUI interaction
- real client GUI movement
- NPC integration

### Unknown or unverified

- end-to-end bot match
- PvP balance
- shield/vote behavior with real clients
- full 30-minute match lifecycle
- winner elimination
- arena reset reliability
- duplicate player-state restoration
- long-running cleanup
- exploit resistance
- crash recovery after interrupted reset
- plugin behavior after hot reload

## 7. Technical decisions

- Java 21 and Paper 1.21.11 API
- Maven compiler/release 21
- JUnit Jupiter 5.12.2
- plugin is package-provided Paper API
- no Git repository or versioned source history
- canonical kit items use persistent data container keys
- inventory layouts are persisted as UUID slot arrays
- match runtime is restored from template instead of reused
- player state is persisted to YAML for crash/lobby restoration
- mob policy cancels all `Mob` spawns globally
- test mode is runtime-only and does not alter authentication
- server uses loopback-only offline mode for local testing
- command and permission namespaces remain `stormroyale.*` even after ZoneWars branding
- Maven artifact branding changed to `ZoneWars` only in the branded build

## 8. Confirmed bugs, risks, and possible exploits

### Medium - primary source kit differs from requested integrated kit

- evidence: `C:\Users\shiwe\StormRoyale\src\main\java\com\stormroyale\KitService.java`
- primary canonical kit has four XP stacks and eight healing splashes
- later integrated and branded builds use one XP stack, three healing splashes, five splash weaving, and one drinkable weaving
- impact: building only the primary root produces a different game balance

### Medium - queue item behavior differs in primary source

- evidence: `StormRoyalePlugin.onInteract` in primary source
- primary source does not reference `QueueItemBehavior`
- primary queue interaction appears to toggle queue during countdown, so clicking may leave the queue instead of reopening voting
- integrated build explicitly calls `QueueItemBehavior.reopensVote(...)`

### Medium - primary lobby slots differ from server final slots

- evidence: primary config and source use 7/8; branded source and installed config use 9/5
- impact: primary build may place lobby items in different positions than deployment

### Medium - installed config has stale winner branding

- evidence: `C:\Users\shiwe\StormRoyaleTestServer\plugins\ZoneWars\config.yml`
- prefix is ZoneWars, but winner remains Storm Royale
- impact: one visible message remains misbranded

### Medium - global mob suppression

- evidence: `MobSpawnPolicy.java` and `StormRoyalePlugin.onCreatureSpawn/onEntitySpawn`
- all mobs are blocked in every world, not only the lobby/arena
- impact: legitimate normal-world mob gameplay is disabled server-wide

### High - player state restoration failures are best-effort

- evidence: `PlayerStateStore.restore(...)`
- restore catches write/runtime failures and logs them but still reports restoration as handled
- impact: crash or I/O failure could leave stale or partially restored player state
- confirmation status: source-confirmed risk, runtime unverified

### High - runtime reset and crash recovery are complex and unverified

- evidence: `ArenaService`, pending reset marker logic in `StormRoyalePlugin.onEnable/onDisable`
- impact: interrupted reset can leave runtime/template mismatches or queue locked
- confirmation status: risk unverified, no crash/restart acceptance test performed

### Medium - loot race or duplication

- evidence: GUI click handling checks inventory and stored contents but does not show a server-side transaction lock
- impact: rapid or concurrent clicks could possibly affect loot duplication/state
- confirmation status: unverified; no GUI/multiplayer acceptance test

### Medium - inventory/crafting restrictions

- evidence: multiple inventory/craft/drop/pickup event handlers in `StormRoyalePlugin`
- impact: legitimate mechanics may be blocked in lobby or active match; bypasses depend on event coverage
- confirmation status: unverified

### High - offline-mode security

- evidence: test-server `server.properties`
- offline mode, loopback binding, no authentication
- impact: local users can impersonate usernames
- confirmation status: server configuration confirmed; safe only as a private loopback test server

## 9. Environment, dependencies, build, and install

### Software

- Windows 11
- Java 21
- Maven POM compiler release 21
- Paper 1.21.11 build 133
- Paper API 1.21.11-R0.1-SNAPSHOT
- JUnit Jupiter 5.12.2
- Citizens soft dependency

### Maven build

For the primary workspace:

```bat
cd /d C:\Users\shiwe\StormRoyale
mvn clean package
```

Do not run builds in the primary workspace while preserving its current source unless explicitly asked; this handoff did not run a build.

For an isolated source tree:

```bat
cd /d C:\Users\shiwe\.copilot\session-state\3a7bc443-e49c-4c94-bf1b-c41b981ffa2d\files\ZoneWars-work
mvn clean package
```

Output artifact:

- `target\ZoneWars.jar`

### Test server install

Before changing server files, stop the server and preserve backups.

Current installed JAR:

- `C:\Users\shiwe\StormRoyaleTestServer\plugins\ZoneWars.jar`

Current start command:

```bat
C:\Users\shiwe\StormRoyaleTestServer\start.bat
```

Start server and connect Minecraft at:

- `127.0.0.1:25585`

Server should remain loopback-only. Do not enable LAN/Internet exposure while offline mode is enabled.

### Test bot harness

Directory:

- `C:\Users\shiwe\StormRoyale\tools\bots`

Dependencies:

- mineflayer 4.39.1

Script:

```bat
cd /d C:\Users\shiwe\StormRoyale\tools\bots
npm install
npm start -- --port 25585 --count 2
```

The bot harness:

- permits only localhost hosts
- limits count to 2-8
- connects in offline auth mode
- issues `/queue`
- performs no movement or combat

### Test server logs

Key read-only server verification logs:

- `C:\Users\shiwe\StormRoyaleTestServer\zonewars-check-console.log`
- `C:\Users\shiwe\StormRoyaleTestServer\zonewars-check-error.log`
- `C:\Users\shiwe\StormRoyaleTestServer\logs\latest.log`

## 10. Actual progress

### Completed

- Maven plugin source implementation exists
- primary source has 19 passing unit tests
- integrated build has 22 passing unit tests
- branded build has 23 passing unit tests
- ZoneWars JAR is installed on the test server
- test server booted and loaded ZoneWars 1.0.0
- runtime arena generated
- mob spawn blocks were verified in lobby, Nether, End, and arena
- test bot harness exists
- test server is stopped
- RCON disabled in current server properties
- old plugin JAR/config backups remain

### Prior reported but not re-run

- separate mob-policy session changed primary source and target
- Maven clean package ran in primary source
- complete integrated build passed 22 tests
- branding build passed 23 tests
- test server received final ZoneWars JAR
- test server list MOTD changed

These statements are not assumptions; they are reported context and should be checked against actual files where needed.

### Prioritized roadmap

1. Choose the canonical source root: integrated or branded build. Do not build from primary until kit/lobby/queue differences are reconciled.
2. Fix the installed config winner text to ZoneWars or make branding consistently ZoneWars in a source-owned config.
3. Restore 8 spawns and 8 chest positions to the canonical source config if the deployment is intended to be reproducible from Maven.
4. Add unit tests for primary-to-integrated kit parity and integrated/brand artifact parity.
5. Implement a complete real-client match acceptance test.
6. Test queue GUI, editor GUI, kit layout, loot GUI, PvP, elimination, winner, and lobby restore.
7. Run a full timed match, then test server stop/restart, reset, template replacement, and crash recovery.
8. Audit event bypasses and loot inventory behavior for dupes/race conditions.
9. Decide whether global mob blocking is intentional or should be limited to configured worlds.
10. Add a source README and Git repository only if explicitly authorized; this handoff creates neither.

## 11. Next-Copilot instructions

1. Read this file before changing code.
2. Treat `C:\Users\shiwe\.copilot\session-state\3a7bc443-e49c-4c94-bf1b-c41b981ffa2d\files\ZoneWars-work` as the current branded candidate source.
3. Treat `C:\Users\shiwe\.copilot\session-state\06d59d5b-110d-45bf-97b4-4d12514add2f\files\StormRoyale-isolated` as the integrated pre-brand source.
4. Do not assume `C:\Users\shiwe\StormRoyale` contains the integrated build. It currently differs.
5. Do not edit Java/config/test/README/server/binary files unless the user explicitly asks for a code change.
6. Preserve all existing files and backups.
7. Do not change test-server data unless the user asks.
8. Before builds, identify exactly which source root is canonical.
9. Verify SHA-256 hashes against this file before copying or deploying JARs.
10. Run tests with Maven only in the selected source root.
11. Do not expose the test server to LAN or Internet while offline mode remains enabled.
12. Keep RCON disabled unless the user explicitly requests loopback RCON testing.
13. Mark GUI, multiplayer, full storm, loot exploit, and crash-recovery work unverified until demonstrated.
14. If a future user asks for implementation, make a focused change, rerun the narrowest relevant Maven test suite, and preserve all unrelated files.

## FIRST MESSAGE FOR THE NEXT COPILOT

Please begin by reading `C:\Users\shiwe\StormRoyale\PROJECT_HANDOFF.md`.

Do not assume the primary workspace is the canonical integrated or branded source. The primary workspace has 19 passing source tests and the old kit/lobby slots, while the integrated StormRoyale source has 22 passing tests and the ZoneWars source/build has 23 passing tests. The deployed JAR in `C:\Users\shiwe\StormRoyaleTestServer\plugins\ZoneWars.jar` matches the branded JAR SHA-256 `E5CB72661EFE64216390188BA5D3FDE2E66E079E3CA4D89B96E3E71E3973B26B`; the old integrated JAR backup matches `A6936BBF2E9C5399EDC6C05797B92462D27E30CA940FCD53F64274CE49F5CE7D`.

Ask the user only what is necessary to choose the canonical source root or to approve a code/server change. Before any implementation, inspect the exact source tree and test reports yourself; do not rely on chat summaries. Preserve server backups and do not expose the loopback-only offline test server.
