package pt.henrique.buildersdream.listener;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.data.Directional;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFadeEvent;
import org.bukkit.event.block.BlockFertilizeEvent;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.block.LeavesDecayEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.world.StructureGrowEvent;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.manager.BlockTracker;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Enforces block-level anti-exploit rules for tracked dream blocks.
 * <p>
 * Rules handled:
 * <ol start="9">
 *   <li>Never drop items when broken (by anyone)</li>
 *   <li>Cannot be moved by pistons</li>
 *   <li>Explosions destroy them without drops (they vanish)</li>
 *   <li>Cannot be picked up by hoppers</li>
 * </ol>
 * Plus the world-driven invariants behind all of them:
 * <ul>
 *   <li>A tracked block must never yield a real item, whatever destroys it
 *       (fluids, popped supports, fire, gravity, mobs).</li>
 *   <li>A location must never stay tracked after its block is gone — a stale
 *       entry would silently eat the next legitimate block placed there.</li>
 *   <li>A tracked block must never <em>generate</em> real blocks (spreading
 *       vines, bone-mealed moss, growing trees, built withers/golems).</li>
 * </ul>
 */
public class BlockProtectionListener implements Listener {

    /** Builder recorded for world-generated tracked positions (piston heads). */
    private static final UUID SYSTEM_BUILDER = new UUID(0L, 0L);

    private final BuildersDream plugin;
    private final BlockTracker blockTracker;

    public BlockProtectionListener(BuildersDream plugin, BlockTracker blockTracker) {
        this.plugin = plugin;
        this.blockTracker = blockTracker;
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 9: Dream blocks never drop items when broken
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (isTracked(event.getBlock()) || formedByTrackedBlueIce(event.getBlock())) {
            event.setDropItems(false);
            event.setExpToDrop(0);
        }
    }

    /**
     * Untracks only once the break is final. Untracking at HIGHEST was a race:
     * another HIGHEST-priority plugin (region protection etc.) could cancel the
     * event after us, leaving the block alive but untracked — mining it again
     * would then give real drops.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreakConfirmed(BlockBreakEvent event) {
        Block block = event.getBlock();
        if (isTracked(block)) {
            untrack(block);
            revertBrittleIceAround(block);
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 10: Cannot be moved by pistons
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block block : event.getBlocks()) {
            if (isTracked(block) || formedByTrackedBlueIce(block)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block block : event.getBlocks()) {
            if (isTracked(block) || formedByTrackedBlueIce(block)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    /**
     * A tracked piston's HEAD materializes at a neighbouring, untracked position when
     * it extends — and the head's loot is the piston item itself. Left untracked, that
     * was a dupe: pause/expire the service, power the dream piston, break the head,
     * receive a very REAL piston. Track the head while extended, untrack on retraction
     * (breaking either half is then covered by rule 9 / BlockDestroyEvent).
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtendTrackHead(BlockPistonExtendEvent event) {
        Block piston = event.getBlock();
        if (!isTracked(piston)) return;
        if (!(piston.getBlockData() instanceof Directional directional)) return;
        Block head = piston.getRelative(directional.getFacing());
        blockTracker.trackBlock(head.getWorld().getName(),
                head.getX(), head.getY(), head.getZ(), SYSTEM_BUILDER);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetractUntrackHead(BlockPistonRetractEvent event) {
        Block piston = event.getBlock();
        if (!isTracked(piston)) return;
        if (!(piston.getBlockData() instanceof Directional directional)) return;
        Block head = piston.getRelative(directional.getFacing());
        if (isTracked(head)) {
            untrack(head);
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 11: Explosions destroy dream blocks without drops
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        shieldFromExplosion(event, event.blockList());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        shieldFromExplosion(event, event.blockList());
    }

    /**
     * Pulls tracked blocks out of the explosion's destroy list so vanilla can never
     * drop them, then — next tick, if the explosion wasn't cancelled — removes them
     * ourselves and untracks.
     * <p>
     * Previously they were only pulled out of the list and untracked immediately,
     * which made them <em>survive</em> the explosion untracked: exploding a dream
     * build and then mining the leftovers yielded real drops.
     */
    private void shieldFromExplosion(Cancellable event, List<Block> blockList) {
        List<Block> tracked = new ArrayList<>();
        blockList.removeIf(block -> {
            if (isTracked(block)) {
                tracked.add(block);
                return true;
            }
            return false;
        });
        if (tracked.isEmpty()) return;

        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (event.isCancelled()) return; // explosion never happened — keep blocks tracked
            for (Block block : tracked) {
                if (!isTracked(block)) continue;
                untrack(block);
                block.setType(Material.AIR); // vanish, drop nothing
            }
        });
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 12: Cannot be picked up by hoppers
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHopperPickup(InventoryMoveItemEvent event) {
        // If the source inventory's holder is a tracked block, cancel the transfer
        if (event.getSource().getHolder() instanceof BlockState blockState) {
            Block block = blockState.getBlock();
            if (isTracked(block)) {
                event.setCancelled(true);
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // World-driven destruction (fluids washing plants away, supports
    // breaking under torches, physics pops...)
    // ──────────────────────────────────────────────────────────────

    /** Paper's catch-all destruction event: suppress the drop... */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockDestroy(BlockDestroyEvent event) {
        if (isTracked(event.getBlock())) {
            event.setWillDrop(false);
        }
    }

    /** ...and untrack once the destruction is final (same two-phase logic as breaks). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDestroyConfirmed(BlockDestroyEvent event) {
        Block block = event.getBlock();
        if (isTracked(block)) {
            untrack(block);
            revertBrittleIceAround(block);
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Entity- and world-driven block changes that would turn a dream
    // block into a real one (or leave a stale tracked location)
    // ──────────────────────────────────────────────────────────────

    /**
     * Gravity and mobs: a falling dream sand/gravel/concrete-powder becomes a
     * FallingBlock entity and lands elsewhere as a REAL, untracked block — an
     * infinite dupe. Endermen stealing, withers eating and crop trampling all
     * come through here too. Tracked blocks simply don't move or change.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent event) {
        if (isTracked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Fading (ice melting, coral drying) would leave the location tracked but empty. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFade(BlockFadeEvent event) {
        if (isTracked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Decaying dream leaves would drop real saplings/sticks. (Belt and braces —
     *  player-placed leaves are persistent and shouldn't decay at all.) */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onLeavesDecay(LeavesDecayEvent event) {
        if (isTracked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /** Dream blocks don't burn away (a burned block would leave a stale tracked spot). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (isTracked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Dream blocks must never GENERATE real blocks
    // ──────────────────────────────────────────────────────────────

    /** Spreading (dream vines growing real vines, grass creeping...) from a tracked source. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent event) {
        if (isTracked(event.getSource()) || hangsFromTracked(event.getSource())) {
            event.setCancelled(true);
        }
    }

    /**
     * True for an icicle whose column, or the block it hangs from, is tracked. Icicles
     * (26.4) grow only under packed ice, and the event names the old tip as the source,
     * so a real icicle under dream packed ice would keep producing real icicles.
     */
    private boolean hangsFromTracked(Block source) {
        if (source.getType() != Material.ICICLE) return false;
        Block above = source;
        do {
            above = above.getRelative(BlockFace.UP);
            if (isTracked(above)) return true;
        } while (above.getType() == Material.ICICLE);
        return false;
    }

    /** Trees/huge fungi growing out of a tracked block would be made of real logs. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        Location loc = event.getLocation();
        if (blockTracker.isTracked(loc.getWorld().getName(),
                loc.getBlockX(), loc.getBlockY(), loc.getBlockZ())) {
            event.setCancelled(true);
        }
    }

    /** Bone meal on a dream block (moss!) converts neighbouring REAL blocks. */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFertilize(BlockFertilizeEvent event) {
        if (isTracked(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    /**
     * Natural growth that materializes a block at a NEW position: sugar cane /
     * cactus / bamboo / kelp gaining a segment, crops maturing on farmland, cave
     * and nether vines extending. The event only carries the position that grows,
     * not its source — for vertical plants the source is the block below (above
     * for hanging growth like weeping vines / pale moss), and a crop's substrate
     * is the farmland underneath. If the growing spot or either vertical
     * neighbour is tracked, the growth would be REAL produce coming out of a
     * dream block — veto it. (A plain veto: nothing is destroyed, so there is
     * nothing to untrack.)
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onGrow(BlockGrowEvent event) {
        Block block = event.getBlock();
        if (isTracked(block)
                || isTracked(block.getRelative(BlockFace.DOWN))
                || isTracked(block.getRelative(BlockFace.UP))) {
            event.setCancelled(true);
        }
    }

    /**
     * Withers / golems built (even partly) from tracked blocks would consume them
     * and drop very real loot — a dream wither skull plus dream soul sand would be
     * a free nether star vending machine.
     *
     * <p>Only the cells the game can actually consume are checked. All three build
     * patterns (golem, snowman, wither) spawn the entity at the bottom-centre
     * pattern block, so the consumed cells are the base column plus the lateral
     * row (either orientation). A wider box would also veto REAL-block patterns
     * that merely sit next to or on top of a dream build — in practice "golems
     * stopped working near dream builds", with no feedback to the player.</p>
     */
    private static final int[][] PATTERN_CELLS = {
            {0, 0, 0}, {0, 1, 0}, {0, 2, 0},              // base, body, head
            {-1, 1, 0}, {1, 1, 0}, {-1, 2, 0}, {1, 2, 0}, // arms / soul sand + skull row (X)
            {0, 1, -1}, {0, 1, 1}, {0, 2, -1}, {0, 2, 1}  // same rows, Z orientation
    };

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBuiltCreature(CreatureSpawnEvent event) {
        switch (event.getSpawnReason()) {
            // BUILD_COPPERGOLEM (1.21.9+): carved pumpkin on a copper block — a
            // 2-block column, covered by the base-column pattern cells below.
            case BUILD_WITHER, BUILD_SNOWMAN, BUILD_IRONGOLEM, BUILD_COPPERGOLEM -> { }
            default -> { return; }
        }
        Block base = event.getLocation().getBlock();
        for (int[] cell : PATTERN_CELLS) {
            Block block = base.getRelative(cell[0], cell[1], cell[2]);
            if (isTracked(block)) {
                event.setCancelled(true);
                plugin.getLogger().info("Blocked " + event.getSpawnReason()
                        + " at " + base.getWorld().getName() + " (" + base.getX() + ", "
                        + base.getY() + ", " + base.getZ() + "): pattern cell ("
                        + block.getX() + ", " + block.getY() + ", " + block.getZ()
                        + ") is a dream block");
                return;
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Utility
    // ──────────────────────────────────────────────────────────────

    private boolean isTracked(Block block) {
        return blockTracker.isTracked(block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
    }

    /** Brittle ice waiting for the next tick to turn back into water; it stays protected meanwhile. */
    private final Set<Block> pendingWater = new HashSet<>();

    private static final BlockFace[] FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};

    /**
     * Water next to blue ice turns into brittle ice (26.4) with no Bukkit event, so dream
     * blue ice would make real brittle ice from a water bucket, again and again. Brittle
     * ice touching tracked blue ice gives no drop and cannot be pushed away.
     */
    private boolean formedByTrackedBlueIce(Block block) {
        if (block.getType() != Material.BRITTLE_ICE) return false;
        if (pendingWater.contains(block)) return true;
        for (BlockFace face : FACES) {
            Block next = block.getRelative(face);
            if (next.getType() == Material.BLUE_ICE && isTracked(next)) return true;
        }
        return false;
    }

    /**
     * When dream blue ice goes, the brittle ice it made turns back into the water it came
     * from, so it cannot be mined once nothing tracked touches it. Runs a tick later: while
     * the blue ice is still there, the water would freeze again at once.
     */
    private void revertBrittleIceAround(Block removed) {
        if (removed.getType() != Material.BLUE_ICE) return;
        List<Block> brittle = new ArrayList<>();
        for (BlockFace face : FACES) {
            Block next = removed.getRelative(face);
            if (next.getType() == Material.BRITTLE_ICE && !isTracked(next)) brittle.add(next);
        }
        if (brittle.isEmpty()) return;
        pendingWater.addAll(brittle);
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            for (Block block : brittle) {
                pendingWater.remove(block);
                if (block.getType() == Material.BRITTLE_ICE && !isTracked(block)
                        && !formedByTrackedBlueIce(block)) {
                    block.setType(Material.WATER);
                }
            }
        });
    }

    private void untrack(Block block) {
        blockTracker.untrackBlock(block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
    }
}
