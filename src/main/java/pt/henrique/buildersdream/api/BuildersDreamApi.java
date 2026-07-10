package pt.henrique.buildersdream.api;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Public API for BuildersDream.
 * <p>
 * Other plugins (Market, DeathChest, etc.) can use this to check for dream items and blocks.
 * Obtain an instance via Bukkit's ServicesManager:
 * <pre>
 *     BuildersDreamApi api = Bukkit.getServicesManager()
 *         .getRegistration(BuildersDreamApi.class).getProvider();
 * </pre>
 */
public interface BuildersDreamApi {

    /**
     * Checks if an ItemStack is a BuildersDream creative item (has the dream_item PDC tag).
     *
     * @param item the item to check (may be null)
     * @return true if the item is a dream item
     */
    boolean isDreamItem(ItemStack item);

    /**
     * Checks if a block at the given coordinates was placed during a BuildersDream service.
     *
     * @param world the world name
     * @param x     block X coordinate
     * @param y     block Y coordinate
     * @param z     block Z coordinate
     * @return true if the block is tracked as a dream block
     */
    boolean isDreamBlock(String world, int x, int y, int z);

    /**
     * Checks if a player currently has an active (or paused) BuildersDream service.
     *
     * @param player the player's UUID
     * @return true if the player has an active service
     */
    boolean hasActiveService(UUID player);
}

