package pt.henrique.buildersdream.api;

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
        return blockTracker.isTracked(world, x, y, z);
    }

    @Override
    public boolean hasActiveService(UUID player) {
        return serviceManager.hasActiveService(player);
    }
}

