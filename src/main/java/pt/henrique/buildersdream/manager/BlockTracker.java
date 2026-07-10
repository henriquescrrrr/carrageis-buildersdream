package pt.henrique.buildersdream.manager;

import pt.henrique.buildersdream.storage.DatabaseManager;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks blocks placed during BuildersDream services.
 * <p>
 * Maintains an in-memory cache ({@code Set<String>}) for fast lookups during
 * event handlers (e.g. BlockBreakEvent). All DB writes are async.
 * <p>
 * Position keys use the format: "world:x:y:z"
 */
public class BlockTracker {

    private final DatabaseManager db;

    /** In-memory cache of tracked block positions for O(1) lookup */
    private final Set<String> trackedPositions = ConcurrentHashMap.newKeySet();

    /**
     * Constructs the BlockTracker.
     *
     * @param db the database manager for persistent storage
     */
    public BlockTracker(DatabaseManager db) {
        this.db = db;
    }

    // ──────────────────────────────────────────────────────────────
    // Initialization
    // ──────────────────────────────────────────────────────────────

    /**
     * Loads all tracked block positions from the database into the in-memory cache.
     * Called once during plugin startup.
     */
    public void loadFromDb() {
        Set<String> positions = db.loadAllBlockPositions();
        trackedPositions.addAll(positions);
    }

    // ──────────────────────────────────────────────────────────────
    // Tracking operations
    // ──────────────────────────────────────────────────────────────

    /**
     * Tracks a newly placed block. Adds to the in-memory cache immediately
     * and persists to the database asynchronously.
     *
     * @param world   the world name
     * @param x       the block's X coordinate
     * @param y       the block's Y coordinate
     * @param z       the block's Z coordinate
     * @param builder the UUID of the player who placed the block
     */
    public void trackBlock(String world, int x, int y, int z, UUID builder) {
        String key = toKey(world, x, y, z);
        trackedPositions.add(key);
        db.trackBlock(world, x, y, z, builder);
    }

    /**
     * Untracks a block (e.g. when broken). Removes from in-memory cache immediately
     * and deletes from the database asynchronously.
     *
     * @param world the world name
     * @param x     the block's X coordinate
     * @param y     the block's Y coordinate
     * @param z     the block's Z coordinate
     */
    public void untrackBlock(String world, int x, int y, int z) {
        String key = toKey(world, x, y, z);
        trackedPositions.remove(key);
        db.untrackBlock(world, x, y, z);
    }

    /**
     * Checks if a block at the given position is tracked as a dream block.
     * This is an O(1) in-memory lookup — safe to call in hot event handlers.
     *
     * @param world the world name
     * @param x     the block's X coordinate
     * @param y     the block's Y coordinate
     * @param z     the block's Z coordinate
     * @return true if the block is tracked
     */
    public boolean isTracked(String world, int x, int y, int z) {
        return trackedPositions.contains(toKey(world, x, y, z));
    }

    /**
     * @return the number of currently tracked blocks (for diagnostics)
     */
    public int getTrackedCount() {
        return trackedPositions.size();
    }

    // ──────────────────────────────────────────────────────────────
    // Internal helpers
    // ──────────────────────────────────────────────────────────────

    /**
     * Creates a position key string for the cache.
     *
     * @return a key in the format "world:x:y:z"
     */
    private static String toKey(String world, int x, int y, int z) {
        return world + ":" + x + ":" + y + ":" + z;
    }
}

