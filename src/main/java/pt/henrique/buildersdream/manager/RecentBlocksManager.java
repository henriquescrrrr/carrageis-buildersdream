package pt.henrique.buildersdream.manager;

import org.bukkit.Material;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks the most-recently picked blocks per player for the quick-access grid in
 * the main menu.
 * <p>
 * The queue is de-duplicated: picking a block that's already in the list moves it
 * back to the front instead of adding a second entry. It is capped at
 * {@link #MAX_RECENT} entries and lives in memory only (reset on relog / restart) —
 * it's a convenience shortcut, not persistent state.
 */
public class RecentBlocksManager {

    /** Maximum number of recent blocks remembered per player. */
    public static final int MAX_RECENT = 10;

    /** Most-recent-first deque of picked materials, keyed by player UUID. */
    private final Map<UUID, Deque<Material>> recent = new ConcurrentHashMap<>();

    /**
     * Records a freshly picked block as the player's most recent.
     * If the material is already remembered it's moved to the front; the list is
     * trimmed to {@link #MAX_RECENT}.
     *
     * @param uuid     the player
     * @param material the picked block material
     */
    public void record(UUID uuid, Material material) {
        Deque<Material> deque = recent.computeIfAbsent(uuid, k -> new ArrayDeque<>());
        synchronized (deque) {
            deque.remove(material);          // de-dup: drop any existing occurrence
            deque.addFirst(material);        // newest at the front
            while (deque.size() > MAX_RECENT) {
                deque.removeLast();          // trim oldest
            }
        }
    }

    /**
     * @param uuid the player
     * @return a most-recent-first snapshot of the player's recent blocks (never null)
     */
    public List<Material> getRecent(UUID uuid) {
        Deque<Material> deque = recent.get(uuid);
        if (deque == null) return List.of();
        synchronized (deque) {
            return new ArrayList<>(deque);
        }
    }

    /**
     * Removes a single material from the player's recent list (e.g. when the block
     * is trashed). No-op if absent.
     */
    public void remove(UUID uuid, Material material) {
        Deque<Material> deque = recent.get(uuid);
        if (deque == null) return;
        synchronized (deque) {
            deque.remove(material);
        }
    }

    /**
     * Drops a material only if it is no longer referenced — used when clearing all
     * dream items. Here we simply clear everything for the player.
     */
    public void clear(UUID uuid) {
        recent.remove(uuid);
    }
}
