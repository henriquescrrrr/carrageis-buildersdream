package pt.henrique.buildersdream.listener;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.persistence.PersistentDataType;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.gui.BdGuiHolder;
import pt.henrique.buildersdream.manager.BlockTracker;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceTier;

/**
 * Enforces item-level anti-exploit rules for dream items.
 * <p>
 * Rules handled:
 * <ol>
 *   <li>Cannot be dropped (PlayerDropItemEvent)</li>
 *   <li>Cannot be moved to ANY container — only within player inventory
 *       (covers shift-click, direct click, number keys, offhand swap and drags)</li>
 *   <li>Cannot be traded</li>
 *   <li>Cannot enter Ender Chest — block opening during CREATIVE service</li>
 *   <li>Removed on death — stripped from drops list (whether or not a service
 *       is still active: orphaned dream items must never hit the ground)</li>
 *   <li>Cannot enter (or leave via) bundles — a bundled dream item would ride
 *       past every container/drop/death protection inside a normal item</li>
 *   <li>Cannot be fed into item-accepting blocks (composter, decorated pot,
 *       flower pot, cake) or handed to entities (item frames, allays, animals)</li>
 * </ol>
 */
public class ItemProtectionListener implements Listener {

    private final NamespacedKey dreamItemKey;
    private final ServiceManager serviceManager;
    private final BlockTracker blockTracker;
    private final LangManager lang;

    public ItemProtectionListener(BuildersDream plugin, ServiceManager serviceManager,
                                  BlockTracker blockTracker, LangManager lang) {
        this.dreamItemKey = new NamespacedKey(plugin, "dream_item");
        this.serviceManager = serviceManager;
        this.blockTracker = blockTracker;
        this.lang = lang;
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 1: Cannot drop dream items
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDrop(PlayerDropItemEvent event) {
        if (isDreamItem(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            lang.send(event.getPlayer(), "item-cannot-drop");
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 2 & 3: Cannot move dream items to containers (or bundles)
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        // Bundles first — this must run in EVERY view (own inventory and our GUIs
        // included), before any early return below. Right-clicking a bundle onto a
        // dream item (or vice versa) tucks the item into the bundle; the bundle
        // itself is not dream-tagged, so it could then be chested, dropped, or kept
        // past expiry with the dream item inside.
        ItemStack cursor = event.getCursor();
        ItemStack current = event.getCurrentItem();
        if ((isBundle(cursor) && isDreamItem(current))
                || (isDreamItem(cursor) && isBundle(current))) {
            event.setCancelled(true);
            lang.send(player, "item-cannot-move");
            return;
        }

        Inventory topInv = event.getView().getTopInventory();

        // If the top inventory is the player's crafting grid or our custom GUI, skip container checks
        if (topInv.getType() == InventoryType.CRAFTING) return;

        // Skip BuildersDream GUIs entirely — GuiListener owns those interactions.
        if (topInv.getHolder() instanceof BdGuiHolder) return;

        // If the top inventory is any container type, block dream items from moving there
        boolean isContainer = isContainerInventory(topInv);
        if (!isContainer) return;

        // SHIFT click from player inventory → items go to top inventory (container)
        if (event.isShiftClick()) {
            if (isDreamItem(current)) {
                event.setCancelled(true);
                lang.send(player, "item-cannot-move");
                return;
            }
        }

        // Direct click in the container area with a dream item on cursor
        Inventory clickedInv = event.getClickedInventory();
        boolean clickedTop = clickedInv != null && clickedInv.equals(topInv);
        if (clickedTop && isDreamItem(cursor)) {
            event.setCancelled(true);
            lang.send(player, "item-cannot-move");
            return;
        }

        // Number key swap — if the hotbar item is a dream item and clicked slot is in container
        if (event.getClick().name().contains("NUMBER_KEY")) {
            ItemStack hotbarItem = player.getInventory().getItem(event.getHotbarButton());
            if (clickedTop && isDreamItem(hotbarItem)) {
                event.setCancelled(true);
                lang.send(player, "item-cannot-move");
                return;
            }
        }

        // Offhand swap (F) — swaps the hovered container slot with the offhand item
        if (event.getClick() == ClickType.SWAP_OFFHAND
                && clickedTop
                && isDreamItem(player.getInventory().getItemInOffHand())) {
            event.setCancelled(true);
            lang.send(player, "item-cannot-move");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;

        Inventory topInv = event.getView().getTopInventory();

        // Skip BuildersDream GUIs entirely — GuiListener owns those interactions
        // (e.g. dragging a dream item onto the picker's trash slot to delete it).
        if (topInv.getHolder() instanceof BdGuiHolder) return;

        // If any dragged item is a dream item and any raw slot is in the top inventory
        if (!isDreamItem(event.getOldCursor())) return;

        int topSize = topInv.getSize();

        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot < topSize) {
                // This slot is in the container — block the drag
                event.setCancelled(true);
                lang.send(player, "item-cannot-move");
                return;
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 4 + block interactions that convert dream items/blocks
    // into real value
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;

        Player player = event.getPlayer();
        Block clicked = event.getClickedBlock();
        Material type = clicked.getType();

        // Rule 4: no Ender Chest during a CREATIVE service
        if (type == Material.ENDER_CHEST && serviceManager.hasActiveService(player.getUniqueId())) {
            PlayerService service = serviceManager.getService(player.getUniqueId());
            if (service != null && service.getTier() == ServiceTier.CREATIVE) {
                event.setCancelled(true);
                lang.send(player, "item-cannot-ender");
                return;
            }
        }

        // Feeding a dream item INTO a block that stores or consumes it:
        //  - composter turns dream leaves/moss into REAL bone meal
        //  - decorated pot / flower pot store it; breaking them later drops it REAL
        //  - cake accepts a dream candle; the candle-cake then drops a REAL candle
        if (isDreamItem(event.getItem())
                && (type == Material.COMPOSTER
                    || type == Material.DECORATED_POT
                    || type == Material.FLOWER_POT
                    || type == Material.CAKE)) {
            event.setCancelled(true);
            lang.send(player, "item-cannot-use");
            return;
        }

        // Tracked dream blocks that hand out real value when used, or that would
        // swallow real property:
        //  - eating a dream cake is free food
        //  - carving a dream pumpkin with shears drops REAL pumpkin seeds
        //  - storing REAL items inside tracked deco (pots, bookshelves, lecterns,
        //    campfires) destroys them when it breaks — rule 9 suppresses container
        //    drops, the shulker bug's mirror image
        if (isTracked(clicked)) {
            boolean cakeBite = type == Material.CAKE || Tag.CANDLE_CAKES.isTagged(type);
            boolean pumpkinCarve = type == Material.PUMPKIN
                    && event.getItem() != null && event.getItem().getType() == Material.SHEARS;
            boolean storesHandItem = event.getItem() != null
                    && (type == Material.DECORATED_POT || type == Material.FLOWER_POT
                        || type == Material.CHISELED_BOOKSHELF || type == Material.LECTERN
                        || type == Material.CAMPFIRE || type == Material.SOUL_CAMPFIRE);
            if (cakeBite || pumpkinCarve || storesHandItem) {
                event.setCancelled(true);
                lang.send(player, "item-cannot-use");
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 5: Remove dream items from death drops
    // ──────────────────────────────────────────────────────────────

    /**
     * No service check here on purpose: even orphaned dream items (service expired
     * while offline, plugin reloaded mid-session...) must never hit the ground.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isDreamItem);
    }

    // ──────────────────────────────────────────────────────────────
    // Prevent using dream items as crafting ingredients
    // ──────────────────────────────────────────────────────────────

    /**
     * If ANY ingredient in the crafting matrix has the dream_item tag,
     * set the result to AIR (cancel the craft). This prevents duplication
     * exploits like dream planks → normal sticks.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareCraft(PrepareItemCraftEvent event) {
        CraftingInventory inv = event.getInventory();
        for (ItemStack ingredient : inv.getMatrix()) {
            if (isDreamItem(ingredient)) {
                inv.setResult(null);
                return;
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Entities must never receive dream items
    // ──────────────────────────────────────────────────────────────

    /**
     * Blocks ANY entity interaction with a dream item in the used hand. Item frames
     * and armor stands display the item (another player takes it out = real item),
     * allays accept it and drop it on death, and animals consume it as breeding food.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        ItemStack used = event.getHand() == EquipmentSlot.OFF_HAND
                ? player.getInventory().getItemInOffHand()
                : player.getInventory().getItemInMainHand();
        if (isDreamItem(used)) {
            event.setCancelled(true);
            lang.send(player, "item-cannot-move");
        }
    }

    /**
     * Blocks equipping dream items onto Armor Stands (belt and braces on top of the
     * blanket entity-interaction rule above).
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        if (isDreamItem(event.getPlayerItem())) {
            event.setCancelled(true);
            lang.send(event.getPlayer(), "item-cannot-move");
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Utility methods
    // ──────────────────────────────────────────────────────────────

    /**
     * Checks if an ItemStack has the dream_item PDC tag.
     */
    private boolean isDreamItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(dreamItemKey, PersistentDataType.BYTE);
    }

    /** True for any bundle variant (colored bundles included — they share BundleMeta). */
    private boolean isBundle(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta() instanceof BundleMeta;
    }

    private boolean isTracked(Block block) {
        return blockTracker.isTracked(block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
    }

    /**
     * Determines if an inventory is a container (not the player's inventory/crafting).
     */
    private boolean isContainerInventory(Inventory inv) {
        return switch (inv.getType()) {
            case CHEST, ENDER_CHEST, HOPPER, DISPENSER, DROPPER,
                 FURNACE, BLAST_FURNACE, SMOKER, BARREL, SHULKER_BOX,
                 BREWING, ANVIL, BEACON, SMITHING, GRINDSTONE, STONECUTTER,
                 CARTOGRAPHY, LOOM, MERCHANT,
                 WORKBENCH, CRAFTER -> true;
            default -> false;
        };
    }
}
