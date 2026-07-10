package pt.henrique.buildersdream.listener;

import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Campfire;
import org.bukkit.block.ChiseledBookshelf;
import org.bukkit.block.DecoratedPot;
import org.bukkit.block.Jukebox;
import org.bukkit.block.Lectern;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.hook.PlayerSettingsHook;
import pt.henrique.buildersdream.manager.BlockTracker;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;
import pt.henrique.buildersdream.model.ServiceTier;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Player-level protections while a BuildersDream service is active.
 * <p>
 * Rules handled:
 * <ol start="13">
 *   <li>While service is active, ALL blocks broken by the player drop nothing
 *       (prevents using fly+haste to farm resources)</li>
 * </ol>
 * Also handles tracking blocks placed with dream items.
 */
public class PlayerProtectionListener implements Listener {

    private final BuildersDream plugin;
    private final ServiceManager serviceManager;
    private final ConfigManager config;
    private final LangManager lang;
    private final BlockTracker blockTracker;
    private final NamespacedKey dreamItemKey;
    private final PlayerSettingsHook settingsHook;

    /** Cooldown map to avoid spamming the "no drops" message */
    private final Map<UUID, Long> noDropMessageCooldown = new ConcurrentHashMap<>();
    private static final long MESSAGE_COOLDOWN_MS = 5000; // 5 seconds

    public PlayerProtectionListener(BuildersDream plugin, ServiceManager serviceManager, ConfigManager config,
                                    LangManager lang, BlockTracker blockTracker, NamespacedKey dreamItemKey,
                                    PlayerSettingsHook settingsHook) {
        this.plugin = plugin;
        this.serviceManager = serviceManager;
        this.config = config;
        this.lang = lang;
        this.blockTracker = blockTracker;
        this.dreamItemKey = dreamItemKey;
        this.settingsHook = settingsHook;
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 13: Suppress ALL drops while service is active
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        PlayerService service = serviceManager.getService(player.getUniqueId());

        if (service != null && service.getState() == ServiceState.ACTIVE && config.isSuppressAllDrops()) {
            // Blocks that STORE items are exempt: they can't be farmed with fly+haste
            // (each one was crafted or found legitimately), and suppressing their drop
            // destroys the player's own property — e.g. breaking a shulker box full of
            // farm materials during a service deleted the box AND everything inside.
            if (storesItems(event.getBlock())) {
                return;
            }
            event.setDropItems(false);
            event.setExpToDrop(0);

            // Send message with cooldown to avoid spam
            long now = System.currentTimeMillis();
            Long lastSent = noDropMessageCooldown.get(player.getUniqueId());
            if (lastSent == null || (now - lastSent) > MESSAGE_COOLDOWN_MS) {
                noDropMessageCooldown.put(player.getUniqueId(), now);
                lang.send(player, "block-no-drops");
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Guard: dream items can only be placed during an ACTIVE creative service
    // ──────────────────────────────────────────────────────────────

    /**
     * Blocks placing a dream item whenever the player doesn't have an ACTIVE service
     * with the block GUI (e.g. while paused, or after expiry/cancel before cleanup).
     * Without this, a dream item that lingered through a pause could be placed as an
     * <em>untracked</em> block and then mined for real drops.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDreamPlaceGuard(BlockPlaceEvent event) {
        if (!isDreamItem(event.getItemInHand())) return;

        PlayerService service = serviceManager.getService(event.getPlayer().getUniqueId());
        if (service == null
                || service.getState() != ServiceState.ACTIVE
                || !service.getTier().includesBlocks()) {
            event.setCancelled(true);
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Track blocks placed with dream items + keep stacks infinite
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        PlayerService service = serviceManager.getService(player.getUniqueId());

        // Only track if the player has a CREATIVE service and the item is a dream item
        if (service != null
                && service.getTier() == ServiceTier.CREATIVE
                && service.getState() == ServiceState.ACTIVE
                && isDreamItem(event.getItemInHand())) {

            Block block = event.getBlock();
            // Doors, beds and double plants place TWO blocks in one event. Track every
            // position, or breaking the untracked half pops the whole thing as a REAL drop.
            if (event instanceof BlockMultiPlaceEvent multi) {
                for (BlockState replaced : multi.getReplacedBlockStates()) {
                    Block placed = replaced.getBlock();
                    blockTracker.trackBlock(
                            placed.getWorld().getName(),
                            placed.getX(), placed.getY(), placed.getZ(),
                            player.getUniqueId());
                }
            } else {
                blockTracker.trackBlock(
                        block.getWorld().getName(),
                        block.getX(), block.getY(), block.getZ(),
                        player.getUniqueId());
            }

            // Play block-place sound if player has it enabled (respects global.sounds)
            UUID uuid = player.getUniqueId();
            boolean globalSounds = settingsHook.getSetting(uuid, "global.sounds", true);
            boolean playSound = settingsHook.getSetting(uuid, "buildersdream.block-place-sound", true);
            if (globalSounds && playSound) {
                player.playSound(block.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_PLACE, 0.5f, 1.2f);
            }

            // Infinite blocks: refill the placed stack back to full next tick (after the
            // vanilla decrement). Capture the exact slot now so a hotbar switch in the
            // meantime can't refill the wrong slot.
            if (config.isInfiniteBlocks()) {
                final int slot = event.getHand() == EquipmentSlot.OFF_HAND
                        ? 40                                   // offhand slot index
                        : player.getInventory().getHeldItemSlot();
                plugin.getServer().getScheduler().runTask(plugin, () -> refillSlot(player, slot));
            }
        }
    }

    /**
     * Tops a dream-block stack at the given inventory slot back up to a full stack,
     * so building never depletes it. No-op if the slot no longer holds a dream item.
     */
    private void refillSlot(Player player, int slot) {
        if (!player.isOnline()) return;
        ItemStack item = player.getInventory().getItem(slot);
        if (!isDreamItem(item)) return;
        int max = Math.max(1, item.getType().getMaxStackSize());
        if (item.getAmount() < max) {
            item.setAmount(max);
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Utility
    // ──────────────────────────────────────────────────────────────

    private boolean isDreamItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(dreamItemKey, PersistentDataType.BYTE);
    }

    /**
     * True for blocks whose broken form carries stored items with it: containers
     * (chests, shulkers, furnaces, hoppers...), plus the item-holding tile entities
     * that aren't plain InventoryHolders.
     */
    private boolean storesItems(Block block) {
        BlockState state = block.getState();
        return state instanceof InventoryHolder
                || state instanceof Campfire
                || state instanceof Jukebox
                || state instanceof Lectern
                || state instanceof DecoratedPot
                || state instanceof ChiseledBookshelf;
    }
}

