# CyuClear User Guide

> [!NOTE]
> Source code in this GitHub repository is archived at `1.5.1` and will no longer receive updates here; for future releases, downloads, and documentation, please visit CyuCloud Nexu: `https://nexu.cyucloud.cn/`

CyuClear cleans ground item drops and excess entities on Minecraft servers, providing scheduled batch cleanup, void bin retrieval, batch rollback recovery, drop grace protection, per-chunk density limits, hotspot tracking, and cross-server cluster sync

---

## Installation & Deployment

1. **Deploy the runtime jar**
   Place the matching jar for your server platform and Minecraft version into the `plugins` folder
2. **First startup generation**
   Start the server to generate configs and rule files; on fresh installs `enabled` in `config.yml` defaults to `false` so you can review rules safely
3. **Review protection lists**
   Open `rules.yml` and confirm item and entity keep lists fit your server gameplay
4. **Enable and check permissions**
   Set `enabled: true` in `config.yml` and run `/cc reload`; players have `cyuclear.use` and `cyuclear.bin.deposit` by default

### Runtime Package Selection

| File | Environment |
| :--- | :--- |
| `cyuclear-paper-1.5.1.jar` | Paper / Purpur 1.21+ (Java 17+) |
| `cyuclear-folia-1.5.1.jar` | Folia 1.21+ (Java 17+) |
| `cyuclear-classic-1.5.1.jar` | Spigot / Paper / Purpur 1.16 ~ 1.20 (Java 8+) |
| `cyuclear-legacy-1.5.1.jar` | Classic Spigot / Bukkit 1.8 ~ 1.15 (Java 8+) |

Deploy only one of the four jars; this guide matches version `1.5.1`, and features and config syntax are identical across platforms

### Generated Files

| File | Purpose | Key Settings |
| :--- | :--- | :--- |
| `config.yml` | Master switch, schedules, scan budget, recovery, and teleport safety | `enabled`, `cleanup`, `performance`, `recovery`, `worlds`, `here-cleanup` |
| `rules.yml` | Drop/entity filter lists, grace timers, chunk limits, and panic threshold | `targets`, `hooks`, `limits.chunk`, `limits.realtime`, `limits.panic` |
| `void-bin.yml` | Void bin open window, stacked view, deposit buffer, and entry filters | `always-open`, `stacked-mode`, `deposit-buffer`, `entry-rules` |
| `areas.yml` | Per-world and 3D region cleanup and bin override rules | `priority`, `worlds`, `area`, `items`, `entities`, `void-bin` |
| `storage.yml` | Cross-server cluster sync and database connections | `cluster.id`, `cluster.server-id`, `cluster.storage`, `redis`, `mysql` |
| `sounds.yml` | Sound effects for alerts, overload warnings, and bin interactions | `sounds.enabled` and per-event sound/volume/pitch |
| `lang/` | Bilingual language files | `zh_cn.yml`, `en_us.yml` |
| `menus/` | GUI menu layouts | `main.yml`, `bin.yml`, `runs.yml`, `recovery.yml`, `hotspots.yml` (10 files total) |

## Quick Start Verification

After setting `enabled: true` and reloading, run these commands in order:

```bash
/cc status
/cc preview
/cc bin
/cc doctor
```

| Command | Verification Check |
| :--- | :--- |
| `/cc status` | Confirm active state, next countdown, throughput profile, and hook detection |
| `/cc preview` | Run a server-wide dry run listing expected removals without deleting anything |
| `/cc bin` | Verify the void bin GUI opens and pages properly |
| `/cc doctor` | Validate all YAML configs, menus, and conflicting rules |

## Permissions

| Permission Node | Description | Default |
| :--- | :--- | :--- |
| `cyuclear.use` | View `/cc help`, open `/cc bin`, and retrieve cleaned items | Everyone |
| `cyuclear.bin.deposit` | Manually deposit items into the void bin via `/cc bin` | Everyone |
| `cyuclear.admin` | Full admin commands (manual cleanup, preview, check, recovery, hotspots, snapshot, reload) | OP |

## Core Cleanup & Protection Rules

Before scheduled cleanup runs, countdown notices are broadcast via chat, ActionBar, or BossBar (default `60, 30, 10, 3` seconds). Admins can trigger manual runs with `/cc items`, `/cc entities`, `/cc all`, or `/cc here`, and cancel active scans with `/cc cancel`

### Drop Grace & Default Protections

- **Drop grace period (`grace`)**: Drops younger than `minimum-age-seconds` (default 10s) are skipped; items in `high-value-list` (`diamond`, `nether_star`, `elytra`, `netherite_ingot`) receive `high-value-minimum-age-seconds` (default 60s)
- **Default kept drops (`targets.items.keep-list`)**: Protects diamonds, nether stars, player heads, enchanted golden apples, elytra, dragon eggs, heart of the sea, totems of undying, tridents, beacons, conduits, netherite ingots/scrap, all shulker boxes (`*_shulker_box`), smithing templates (`*_smithing_template`), and spawn eggs (`*_spawn_egg`)
- **Default kept entities (`targets.entities`)**: Enables `named`, `tamed`, `no-despawn`, `events.raid`, and `player-owned-pokemon` protections; keeps armor stands, item frames, paintings, villagers, wandering traders, ender dragon, wither, boats, rafts, minecarts, display entities, plus smart protection for traded villagers, workstation villagers, iron farm core villagers, and powered minecarts

### Filter Modes & Matching Syntax (`rules.yml`)

Both `targets.items` and `targets.entities` support three modes:
- `BLACKLIST`: Clean everything by default except matches in `keep-list`
- `WHITELIST`: Keep everything by default except matches in `clean-list`
- `PARALLEL`: Evaluate both lists together; `keep-list` wins on conflicts

Entries accept vanilla IDs and third-party prefixes (`ia:`, `ce:`, `ox:`, `mythic:`, `pokemon:`), with per-line prefixes:
- `exact:`: Exact identifier match (e.g. `minecraft:diamond`)
- `wildcard:`: Wildcard `*` match (e.g. `wildcard:minecraft:*_shulker_box`)
- `regex:`: Regular expression match (e.g. `regex:^ia:custom_.+`)
- **Name & Lore rules**: `name-rules` and `lore-rules` filter by display name and lore with color stripping (`strip`/`keep`) and optional `force-clean`

### Chunk Limits, Realtime Interception & Panic Mode (`rules.yml`)

| Config Key | Default | Description |
| :--- | :--- | :--- |
| `limits.chunk.items.soft-threshold` / `threshold` | `1000` / `1600` | Soft alert and hard per-chunk item cap (`0` disables) |
| `limits.chunk.entities.mode` | `SAFE` | Entity limit mode: `SAFE` (pressure tracking) / `STRICT` (hard spawn cap) / `OFF` |
| `limits.chunk.entities.soft-threshold` / `threshold` | `300` / `500` | Soft alert and hard per-chunk entity cap (`spawn-window-millis`: `1000` ms) |
| `limits.chunk.hotspot` | `enabled: true` | Tracks overloaded chunks (`retention-seconds: 300`, `max-records: 80`) |
| `limits.realtime.enabled` | `false` | Realtime projectile/entity spawn filter (arrows, tridents, fireballs, etc.) |
| `limits.panic.enabled` | `false` | Emergency cleanup when global entities exceed `5000`, or via `tps-trigger` on sustained low TPS / high MSPT (hotspots first) |
| `limits.vehicle-stack` | `enabled: true` (`4` minecarts / `3` boats) | Per-block minecart and boat stack cap; blocks or cleans stacked vehicles while protecting passengers, non-empty containers, and named vehicles |
| `limits.mob-stack` | `enabled: false` (`12` per block) | Per-block mob cramming cap for dense farms, automatically skipping protected and kept mobs |
| `limits.xp-merge` | `enabled: true` (merge at `4+` orbs) | Merges same-block XP orbs without losing XP (capped at `32767` per orb) |
| `hooks.mythic-mobs` / `craft-engine` | `true` / `true` | MythicMobs entity detection, CraftEngine furniture protection, and limit exclusions |
| `hooks.pokemon` / `hooks.mods` | `auto` / `auto` | Auto-detects Cobblemon / Pixelmon (8 one-click protections) and hybrid-server mod entities; skipped on vanilla servers |

## Void Bin & Recovery Center (`void-bin.yml` / `config.yml`)

Items removed by scheduled cleanup enter the shared void bin according to `entry-rules` so players can recover them with `/cc bin`. When `recovery.enabled` is `true`, admins can browse cleanup batches via `/cc runs` and restore items via `/cc recover <runId>`

| Config Key | Default | Description |
| :--- | :--- | :--- |
| `void-bin.enabled` / `always-open` | `true` / `false` | Enables the void bin and keeps it permanently open (otherwise opens for `expire-seconds: 60`) |
| `void-bin.stacked-mode` | `false` | Merges identical items into stacked slots showing total counts |
| `void-bin.deposit-buffer.enabled` | `true` | Routes player deposits through a personal confirmation drawer before entering the public bin |
| `void-bin.entry-rules.cleanup-recovery` | `default: "allow"` | Controls which cleaned drops enter the bin; add low-value clutter to `deny-list` |
| `void-bin.entry-rules.player-deposit` | `default: "allow"` | Controls player manual deposits (`protect-cleanup-kept-items` and `deny-non-empty-containers` default `false`) |
| `void-bin.claim-cooldown` / `claim-audit` | `false` (`10s`) / `true` | Retrieval cooldown (`cyuclear.admin` bypasses) and claim audit logs (`/cc history`) |
| `recovery.enabled` | `false` | Saves batch snapshots (`scheduled`/`manual`/`panic`) for `72` hours up to `50` runs |

## Per-Area Rules (`areas.yml`)

Configure per-world or 3D bounding-box rules in `areas.yml` (omitting `area` applies the rule to the entire listed world):

```yaml
areas:
  enabled: false
  rules:
    spawn-zone:
      enabled: true
      priority: 100
      worlds: ["world"]
      area:
        min: { x: -100, y: -64, z: -100 }
        max: { x: 100, y: 320, z: 100 }
      items:
        mode: blacklist
        keep: ["DIAMOND", "NETHERITE_INGOT"]
      entities:
        mode: keep_all
      void-bin:
        cleanup-recovery: { mode: inherit }
```

| Field | Description |
| :--- | :--- |
| `priority` | Match priority; higher values match first |
| `worlds` / `area` | Target worlds and optional 3D `min` / `max` bounds |
| `items.mode` / `entities.mode` | Accepts `inherit` / `keep_all` / `clean_all` / `blacklist` / `whitelist` / `parallel` |
| `void-bin` | Independent `cleanup-recovery` and `player-deposit` rules for the area |

## Cross-Server Cluster Sync (`storage.yml`)

Enable cluster sync in `storage.yml` across multiple sub-servers to share cleanup timers and void bin contents (nodes must share compatible plugin protocol and domain; check with `/cc cluster`):

```yaml
cluster:
  enabled: true
  id: "default"
  server-id: "survival-1"
  heartbeat-seconds: 1
  member-timeout-seconds: 20
  storage: "redis"
  redis:
    host: "127.0.0.1"
    port: 6379
```

| Option | Default | Description |
| :--- | :--- | :--- |
| `cluster.enabled` / `id` / `server-id` | `false` / `"default"` / `""` | Cluster toggle, shared group ID, and unique sub-server node ID |
| `cluster.heartbeat-seconds` / `member-timeout-seconds` | `1` / `20` | Heartbeat interval and offline timeout in seconds |
| `cluster.storage` | `"redis"` | Backend type: `redis` or `mysql` (MySQL `8.0+`, default prefix `cyuclear_`) |

To inspect cluster health, active members, Leader node, and countdowns from a Velocity or BungeeCord proxy console, install `CyuClear-Proxy`

## Main Config Reference (`config.yml`)

```yaml
config-version: 150
config-layout: 7
enabled: false
language: "zh_cn"
cleanup:
  interval-seconds: 600
  warning-times: [60, 30, 10, 3]
performance:
  profile: "FAST"
  scan:
    max-chunks-per-tick: 600
    max-millis-per-tick: 15
```

| Option | Default | Description |
| :--- | :--- | :--- |
| `enabled` / `language` | `false` / `"zh_cn"` | Global master switch and default language (`zh_cn` / `en_us` / `auto`, auto-releases localized config comments & menus on first install) |
| `update-check` | `true` | Checks for new plugin releases on startup without affecting runtime |
| `cleanup.interval-seconds` / `warning-times` | `600` / `[60, 30, 10, 3]` | Cleanup interval (seconds) and pre-cleanup alert timings |
| `cleanup.warning-output` | `chat: true` | Toggle `chat`, `actionbar`, and `bossbar` (color and segmented style) |
| `performance.profile` | `"FAST"` | Throughput preset: `CONSERVATIVE` / `BALANCED` / `FAST` / `EXTREME` |
| `performance.scan` | `600` chunks / `15` ms | Max chunks and time budget per tick; unloaded chunks are always skipped |
| `performance.candidate-index` | `enabled: true` / `6` | Prioritizes player/active chunks and runs full scans every N cycles |
| `performance.folia` | `1024` / `1024` | Max active region tasks and dispatched chunks per tick on Folia |
| `emergency.chunk-load-sweep` / `chunk-unload-sweep` | `false` / `false` | Optional sweep on chunk load or unload |
| `worlds.mode` / `list` | `blacklist` / `["test_world"]` | World filter (`blacklist` / `whitelist`; list accepts `*` or `all`) |
| `teleport.landing-protection` / `back` | `true` (`5s`) / `true` (`300s`) | Invulnerability duration on hotspot teleport and `/cc back` retention |
| `here-cleanup.enabled` | `true` | Enables `/cc here` single-chunk cleanup |

## Command Reference

Main command `/cyuclear` with aliases `/cc` and `/cbin`; help lines are permission-filtered and click-to-fill

| Command Syntax | Executor | Permission | Description |
| :--- | :--- | :--- | :--- |
| `/cc help [topic] [page]` | Player / Console | `cyuclear.use` | View grouped interactive command help (alias `?`) |
| `/cc bin` | Player | `cyuclear.use` | Open the shared void bin (opens deposit buffer if pending items exist) |
| `/cc check` | Player | `cyuclear.admin` | Inspect the entity/drop under crosshair and trace rule hits (alias `inspect`) |
| `/cc preview` | Player / Console | `cyuclear.admin` | Dry-run full cleanup scan without deleting anything |
| `/cc items` / `entities` / `all` | Player / Console | `cyuclear.admin` | Manually run drop, entity, or combined cleanup |
| `/cc here [items\|entities\|all]` | Player | `cyuclear.admin` | Clean only the chunk under your feet |
| `/cc cancel` | Player / Console | `cyuclear.admin` | Cancel an active scan/cleanup run |
| `/cc menu` | Player | `cyuclear.admin` | Open the admin GUI panel (alias `admin`) |
| `/cc runs [page]` | Player / Console | `cyuclear.admin` | List past cleanup runs |
| `/cc run <runId> [details\|reasons]` | Player / Console | `cyuclear.admin` | Inspect batch details or reason breakdown (opens recovery GUI for players) |
| `/cc recover <runId>` | Player | `cyuclear.admin` | Open the recovery GUI for a past cleanup batch |
| `/cc hotspots [page]` | Player / Console | `cyuclear.admin` | List chunks with high entity density |
| `/cc tp <world> <cx> <cz>` | Player | `cyuclear.admin` | Teleport to chunk, `<x> [y] <z>`, or `back` (aliases `teleport`/`goto`) |
| `/cc back` | Player | `cyuclear.admin` | Return to pre-teleport location |
| `/cc history [player] [page]` | Player / Console | `cyuclear.admin` | View void bin claim audit logs |
| `/cc status` | Player / Console | `cyuclear.admin` | View status, countdown, throughput settings, and hook states |
| `/cc doctor` | Player / Console | `cyuclear.admin` | Validate configs, menus, and conflicting rules (alias `validate`) |
| `/cc snapshot` | Player / Console | `cyuclear.admin` | Save a manual backup snapshot of all configs to `backup/` |
| `/cc lang <zh_cn\|en_us\|auto> [--files]` | Player / Console | `cyuclear.admin` | Switch language at runtime (alias `language`; add `--files` to back up and rewrite config comments and menus while preserving settings) |
| `/cc cluster` | Player / Console | `cyuclear.admin` | View cluster connection, members, and Leader status |
| `/cc reload` | Player / Console | `cyuclear.admin` | Backup configs and reload all settings, rules, langs, and menus |

## PlaceholderAPI Placeholders

When PlaceholderAPI is installed, identifier `cyuclear` exposes:

| Placeholder | Description |
| :--- | :--- |
| `%cyuclear_enabled%` / `%cyuclear_active%` | Config master switch / active runtime status (`true` / `false`) |
| `%cyuclear_interval_seconds%` / `%cyuclear_countdown%` / `%cyuclear_countdown_text%` | Cleanup interval (s) / remaining seconds / formatted countdown (e.g. `4m`) |
| `%cyuclear_is_running%` / `%cyuclear_run_id%` / `%cyuclear_run_origin%` / `%cyuclear_run_status%` | Active scan state / current run ID / origin / status |
| `%cyuclear_run_queued_chunks%` / `processed_chunks` / `failed_chunks` | Queued / processed / failed chunk counts for active run |
| `%cyuclear_run_scanned_entities%` / `run_items` / `run_entities` | Scanned entities / removed items / removed entities in active run |
| `%cyuclear_last_items%` / `last_entities` / `last_total` | Removed items / entities / total in last run |
| `%cyuclear_last_time%` / `last_time_text%` | Duration of last run in ms / formatted text |
| `%cyuclear_bin_enabled%` / `bin_open%` / `bin_always_open%` / `bin_stacked%` | Void bin toggle / open state / always-open / stacked display |
| `%cyuclear_bin_countdown%` / `bin_countdown_text%` / `bin_claim_cooldown%` | Remaining bin open seconds / formatted text / player claim cooldown |
| `%cyuclear_bin_has_items%` / `bin_item_types%` | Whether bin has items / number of unique item types |
| `%cyuclear_candidate_index%` / `candidate_chunks%` / `profile%` | Candidate index toggle / candidate chunk count / throughput profile |
| `%cyuclear_scan_chunks_per_tick%` / `scan_budget_millis%` | Max chunks scanned per tick / tick budget in ms |
| `%cyuclear_items_enabled%` / `entities_enabled%` / `realtime_enabled%` / `recovery_enabled%` | Toggles for items, entities, realtime filter, and recovery |
| `%cyuclear_cluster_enabled%` / `cluster_active%` / `heuristics_enabled%` | Cluster toggle / active cluster state / heuristics toggle |
| `%cyuclear_rules_total%` / `rules_items%` / `rules_entities%` | Loaded total / item / entity rule counts |
| `%cyuclear_platform%` / `version%` / `config_version%` | Platform (`paper`/`folia`/`classic`/`legacy`) / plugin version / config version |
| `%cyuclear_chunk_x%` / `chunk_z%` / `chunk_world%` | Player current chunk X / Z and world name |
| `%cyuclear_chunk_state%` / `chunk_is_hotspot%` / `chunk_is_breaker%` | Current chunk state / hotspot flag / breaker flag |
| `%cyuclear_chunk_triggers%` / `chunk_cleaned_total%` | Overload triggers and total cleaned count in current chunk |
| `%cyuclear_hotspots_total%` / `hotspots_breakers%` / `has_breakers%` | Server-wide hotspot count / breaker count / any active breakers |

## Troubleshooting

| Issue | Where to Check |
| :--- | :--- |
| No scheduled cleanup runs after install | `enabled` in `config.yml` defaults to `false`; review `rules.yml`, set `enabled: true`, and run `/cc reload` |
| Recovering accidentally cleared items | Players run `/cc bin` while open; with `recovery.enabled: true`, admins use `/cc runs` and `/cc recover <runId>` |
| Specific custom item or mob gets flagged | Look at it and run `/cc check` to see the matched rule, then add its ID, name, or lore to `keep-list` in `rules.yml` |
| Lag spikes from dense mob farms | Run `/cc hotspots` and `/cc tp` to inspect, adjust `limits.chunk` thresholds, or run `/cc here` |
| Switching cores or upgrading from 1.4.7 | All four jars share identical config and rule formats; swap only the plugin jar, and legacy `menu/` migrates automatically to `menus/` on startup |
