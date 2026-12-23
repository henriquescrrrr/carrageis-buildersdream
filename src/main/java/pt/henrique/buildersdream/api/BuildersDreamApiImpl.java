package pt.henrique.buildersdream.api;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.inventory.ItemStack;
import pt.henrique.buildersdream.manager.BlockTracker;
import pt.henrique.buildersdream.manager.ServiceManager;

import java.util.UUID;

/**
 * Default implementation of the BuildersDream public API.
 * <p>
 * Registered in Bukkit's ServicesManager so other plugins (Market, DeathChest, etc.)
 * can query dream items and blocks without a compile-time dependency.
 */
public class BuildersDreamApiImpl implements BuildersDreamApi {

    private final ServiceManager serviceManager;
    private final BlockTracker blockTracker;

    public BuildersDreamApiImpl(ServiceManager serviceManager, BlockTracker blockTracker) {
        this.serviceManager = serviceManager;
        this.blockTracker = blockTracker;
    }

    @Override
    public boolean isDreamItem(ItemStack item) {
        return serviceManager.isDreamItem(item);
    }

    @Override
    public boolean isDreamBlock(String world, int x, int y, int z) {
        return blockTracker.isTracked(world, x, y, z) || isBrittleIceFromDreamBlueIce(world, x, y, z);
    }

    /**
     * Brittle ice that water next to dream blue ice turned into (26.4). The server fires no
     * event for it, so it is untracked, but it must not drop either.
     */
    private boolean isBrittleIceFromDreamBlueIce(String worldName, int x, int y, int z) {
        World world = Bukkit.getWorld(worldName);
        if (world == null || !world.isChunkLoaded(x >> 4, z >> 4)) return false;
        Block block = world.getBlockAt(x, y, z);
        if (block.getType() != Material.BRITTLE_ICE) return false;
        for (BlockFace face : FACES) {
            Block next = block.getRelative(face);
            if (next.getType() == Material.BLUE_ICE
                    && blockTracker.isTracked(worldName, next.getX(), next.getY(), next.getZ())) {
                return true;
            }
        }
        return false;
    }

    private static final BlockFace[] FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST, BlockFace.UP, BlockFace.DOWN};

    @Override
    public boolean hasActiveService(UUID player) {
        return serviceManager.hasActiveService(player);
    }
}

