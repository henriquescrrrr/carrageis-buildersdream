        # BuildersDream

**Limited Creative Mode Service Plugin for Paper 1.21.1+**

BuildersDream lets players purchase a timed "creative-lite" service: building blocks from a GUI, flight, and haste for a configurable duration. Two service tiers are available, and every item/block interaction is locked down with strict anti-exploit protections.

---

## Features

### Service Tiers

| Tier | Default Cost | Fly | Haste | Blocks | Default Duration |
|------|-------------|-----|-------|--------|-----------------|
| **Creative** | $50,000 | | | Full block GUI | 3 hours |
| **Fly-Only** | $15,000 | | | No blocks | 3 hours |

### Core Functionality

- **Timed service** — timer counts down while the player is online (periodic autosave means a server crash never costs remaining time)
- **Purchase confirmation** — buying opens a confirm dialog first; a stray click can't spend 50k
- **Pause system** — up to 3 manual pauses per service; disconnecting auto-pauses for free. Pausing strips the creative items (they're no longer usable while paused) and restores the block-menu opener on resume. Resuming respects an active combat fly-lock
- **Block picker GUI** — paginated category-based block selector (12 categories, hundreds of blocks)
- **Middle-click pick-block** — creative-parity pick-block for Creative-tier players: if the picked block isn't in the inventory, a dream copy lands in the hotbar (uses Paper's server-side `PlayerPickBlockEvent`, 1.21.4+ behaviour). Wall/crop variants resolve to their placeable item; excluded blocks are refused with an action-bar note; a real item occupying the slot is relocated, never destroyed. Toggle via `blocks.pick-block`
- **Infinite blocks** — dream block stacks never run out while the service is active; they refill as you build (toggle via `blocks.infinite-blocks`)
- **Hostile mobs ignore builders** — while a service is active (any tier), hostile mobs don't target the player, just like vanilla creative; existing aggro is cleared when the service activates or resumes. Mob-vs-mob targeting and pets defending their owner are untouched. Toggle via `combat.hostile-mobs-ignore-builders`
- **Recent-blocks grid** — the 10 most-recently picked blocks appear in a centered grid on the main menu for one-click re-access
- **Chat block search** — a search button (or `/builder search <query>`) lets players find blocks by name, just like creative mode's search bar
- **Delete / trash slot** — a creative-style delete slot in the block picker: drop a creative item on it to delete that stack, or shift-click to clear them all
- **Configurable haste** — near-instant block breaking by default for a true creative feel; tune via `haste-level` in config
- **Per-player language** — supports `en_US`, `pt_PT`, `fr_FR` via PlayerSettings API
- **Per-player preferences** — timer display (action bar / boss bar / off), expiry warning, and block-place sound, all via PlayerSettings
- **Dual economy** — MultiBank (primary) with Vault fallback, 100% async

### Anti-Exploit Protections

Every interaction with dream items and blocks is locked down:

#### Item-level (PDC-tagged items):
Cannot be dropped
Cannot be moved to ANY container (chests, shulkers, furnaces, hoppers, barrels, etc.) — covers shift-click, direct clicks, number keys, offhand swap (F) and drags
Cannot enter (or leave via) bundles
Cannot be traded
Cannot be used as crafting ingredients
Cannot be fed into item-accepting blocks (composter, decorated pot, flower pot, cake)
Cannot be given to entities (item frames, armor stands, allays, animal feeding)
Cannot enter Ender Chest (blocked during Creative service)
Removed on death — stripped from drops list, never go to DeathChest (even if the service already ended)
Removed on service expiry (inventory, armor, offhand, cursor, own crafting grid, Ender Chest)
Removed on login whenever the player has no service
Cannot be sold on Market (API exposed for other plugins)

#### Block-level (tracked in SQLite):
Never drop items when broken — by anyone (untracked only once the break is final, so a protection plugin cancelling the event can't desync the tracker)
Cannot be moved by pistons
Explosions destroy them with no drops (previously they *survived* explosions untracked — mining the leftovers gave real drops)
Cannot be picked up by hoppers
Gravity blocks (sand, gravel, concrete powder) don't fall — a falling dream block would land as a REAL block
Don't burn, fade (ice/coral), or leaf-decay away
Don't spread (vines/grass), grow (trees), or accept bone meal (dream moss converting real stone) — a dream block can never *generate* real blocks
Can't be part of a built wither / snow golem / iron golem (free nether stars otherwise)
Doors, beds and double plants have BOTH halves tracked
Piston heads of tracked pistons are tracked while extended (breaking the head dropped a REAL piston)
Dream cake can't be eaten; dream pumpkins can't be sheared for real seeds
Tracked deco that stores items (decorated/flower pots, chiseled bookshelves, lecterns, campfires) rejects ALL items — stored real items would be destroyed on break
Any world-driven destruction (fluids, popped supports) drops nothing and untracks the spot

#### Player-level (during active service):
ALL blocks broken by the player drop nothing (prevents fly+haste resource farming)
**Exception:** blocks that STORE items (chests, shulker boxes, furnaces, pots, lecterns, jukeboxes, campfires...) always drop normally — they aren't farmable, and suppressing them destroyed the player's own property (a shulker box broken during a service lost its entire contents)
Fly disabled in PvP combat (via CombatLOG integration + built-in detection, both directions, projectiles included). PvE hits only cut fly when `combat.mob-combat-disables-fly` is enabled (off by default — punching a mob mid-build no longer costs the flight)
60-second clean period after combat ends before fly re-enables (pause/resume can't bypass it)
Fall damage cancelled when fly is disabled due to combat
30s of Slow Falling whenever flight is removed mid-air (expiry/cancel/pause) — the timer running out is not a death sentence

### Excluded Blocks

The block picker explicitly excludes dangerous/exploitable blocks:
- All ores and valuable blocks (diamond, emerald, netherite, gold, iron, etc.)
- Item movement blocks (hoppers, droppers, dispensers)
- All shulker boxes, ender chests, TNT
- Command blocks, spawners, beacons, conduits
- Enchanting tables, brewing stands, anvils
- Creative-only blocks (bedrock, barrier, light, structure blocks)
- Chests, furnaces, barrels (all containers)
- Wither skeleton skulls (free wither summons → real nether stars)
- Respawn anchors (overworld explosion griefing), budding amethyst
- Sculk catalysts (real-XP sculk farms), bee nests (real honeycomb)
- Infested blocks (breaking them spawns real silverfish)
- Potent sulfur (26.2) — over lava, or under water with magma below, it becomes a geyser
  that launches every entity above it: a free launch and grief device

---

## Commands

| Command | Permission | Description |
|---------|-----------|-------------|
| `/builder` | `buildersdream.use` | Opens the main menu GUI |
| `/builder blocks` | `buildersdream.use` | Opens the block picker (Creative tier only) |
| `/builder search <query>` | `buildersdream.use` | Opens block search results for the query (Creative tier only) |
| `/builder pause` | `buildersdream.use` | Pauses the service (uses a pause slot) |
| `/builder resume` | `buildersdream.use` | Resumes a paused service |
| `/builder cancel` | `buildersdream.use` | Cancels the service (no refund) |
| `/builder status` | `buildersdream.use` | Shows remaining time in chat |
| `/builder reload` | `buildersdream.admin` | Reloads configuration and language files |
| `/builder forcecancel <player>` | `buildersdream.admin` | Force-cancels a player's service |
| `/builder inspect <player>` | `buildersdream.admin` | Shows a player's service details |

**Aliases:** `/bd`, `/bdream`

---

## Permissions

| Permission | Default | Description |
|-----------|---------|-------------|
| `buildersdream.use` | `true` | Allows purchasing and using services |
| `buildersdream.admin` | `op` | Admin commands (reload, force-cancel, inspect) |

---

## Configuration

All settings are in `config.yml`:

- **Service tiers** — enable/disable, cost, duration, max pauses, haste level
- **Economy** — auto-detect or force MultiBank/Vault
- **Combat** — clean period seconds, fall damage cancellation, whether PvE cuts fly (`mob-combat-disables-fly`, default off), hostile-mob apathy toggle (`hostile-mobs-ignore-builders`, default on)
- **Blocks** — suppress all drops while service active (item-storing blocks are always exempt), creative-style middle-click pick-block (`pick-block`, default on)
- **GUI** — titles, items per page
- **Cleanup** — clean ender chest on expiry (death/join stripping is always on)
- **Storage** — SQLite database file name

---

## Dependencies

| Plugin | Required | Purpose |
|--------|----------|---------|
| **MultiBank** | No | Primary economy provider |
| **Vault** | No | Fallback economy provider |
| **PlayerSettings** | No | Per-player language & preference detection |
| **CombatLOG** | No | Combat-based fly management |

At least one economy provider (MultiBank or Vault) must be installed for service purchases to work.

---

## Public API

Other plugins can check for dream items/blocks via Bukkit's ServicesManager:

```java
BuildersDreamApi api = Bukkit.getServicesManager()
    .getRegistration(BuildersDreamApi.class).getProvider();

// Check if an item is a dream item (e.g., before allowing Market listing)
boolean isDream = api.isDreamItem(itemStack);

// Check if a block was placed during a BuildersDream service
boolean isDreamBlock = api.isDreamBlock("world", x, y, z);

// Check if a player has an active service
boolean hasService = api.hasActiveService(playerUuid);
```

---

## Technical Details

- **Target:** Paper 1.21.1+, Java 21
- **Build:** Gradle (Kotlin DSL)
- **Formatting:** Adventure API with MiniMessage
- **Commands:** Brigadier via Paper lifecycle API
- **Storage:** SQLite (WAL mode) for services and block tracking
- **Caching:** In-memory `ConcurrentHashMap` for O(1) block lookups in event handlers
- **Economy:** 100% async — never `.join()` or `.get()` on futures
- **PDC Tag:** `NamespacedKey(plugin, "dream_item")` → `PersistentDataType.BYTE, (byte) 1`

---

## Building

```bash
./gradlew build
```

The compiled JAR will be in `build/libs/`.

---

## License

All rights reserved. © Henrique

