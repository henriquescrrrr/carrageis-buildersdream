package pt.henrique.buildersdream.gui;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.manager.RecentBlocksManager;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.BlockCategory;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;
import pt.henrique.buildersdream.model.ServiceTier;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Handles all interactions within BuildersDream GUI inventories.
 * <p>
 * Routing is done via {@link BdGuiHolder} (the inventory's holder) rather than by
 * parsing titles, so detection is exact and the open category / page / search
 * results are read straight off the holder.
 */
public class GuiListener implements Listener {

    private final BuildersDream plugin;
    private final ServiceManager serviceManager;
    private final LangManager lang;

    private final MainMenuGui mainMenuGui;
    private final BlockPickerGui blockPickerGui;
    private final CategoryGui categoryGui;
    private final SearchGui searchGui;

    private final NamespacedKey dreamItemKey;

    /** Players whose next chat line should be captured as a block search query. */
    private final Set<UUID> awaitingSearch = ConcurrentHashMap.newKeySet();

    public GuiListener(BuildersDream plugin, ServiceManager serviceManager, ConfigManager config,
                       LangManager lang, RecentBlocksManager recentBlocks) {
        this.plugin = plugin;
        this.serviceManager = serviceManager;
        this.lang = lang;
        this.dreamItemKey = new NamespacedKey(plugin, "dream_item");

        this.mainMenuGui = new MainMenuGui(config, lang, serviceManager, recentBlocks);
        this.blockPickerGui = new BlockPickerGui(lang);
        this.categoryGui = new CategoryGui(config, lang, dreamItemKey);
        this.searchGui = new SearchGui(lang, dreamItemKey);
    }

    // ──────────────────────────────────────────────────────────────
    // Public accessors for opening GUIs from commands / other listeners
    // ──────────────────────────────────────────────────────────────

    public MainMenuGui getMainMenuGui()       { return mainMenuGui; }
    public BlockPickerGui getBlockPickerGui()  { return blockPickerGui; }
    public CategoryGui getCategoryGui()        { return categoryGui; }
    public SearchGui getSearchGui()            { return searchGui; }

    // ──────────────────────────────────────────────────────────────
    // Click handling
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof BdGuiHolder holder)) return;

        Inventory clicked = event.getClickedInventory();
        boolean clickedTop = clicked != null && clicked.equals(event.getView().getTopInventory());

        switch (holder.getType()) {
            case MAIN -> {
                event.setCancelled(true);
                if (clickedTop) handleMainMenuClick(player, event.getRawSlot());
            }
            case PICKER -> handlePickerClick(event, player, clickedTop);
            case CATEGORY -> {
                event.setCancelled(true);
                if (clickedTop) handleCategoryClick(player, holder, event.getRawSlot());
            }
            case SEARCH -> {
                event.setCancelled(true);
                if (clickedTop) handleSearchClick(player, holder, event.getRawSlot());
            }
            case CONFIRM -> {
                event.setCancelled(true);
                if (clickedTop) handleConfirmClick(player, holder, event.getRawSlot());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getView().getTopInventory().getHolder() instanceof BdGuiHolder holder)) return;

        int topSize = event.getView().getTopInventory().getSize();
        boolean touchesTop = event.getRawSlots().stream().anyMatch(s -> s < topSize);

        // Only the picker's trash slot accepts a drag (to delete the dragged item).
        if (holder.getType() == BdGuiHolder.Type.PICKER) {
            if (!touchesTop) return; // dragging within the player's own inventory — allow
            boolean onlyTrash = event.getRawSlots().stream()
                    .allMatch(s -> s == BlockPickerGui.TRASH_SLOT);
            event.setCancelled(true);
            if (onlyTrash && isDreamItem(event.getOldCursor())
                    && !serviceManager.isMenuItem(event.getOldCursor())) {
                // Delete the dragged stack: clear the cursor next tick (it's restored on cancel).
                plugin.getServer().getScheduler().runTask(plugin, () -> player.setItemOnCursor(null));
                lang.send(player, "item-deleted");
            }
            return;
        }

        // All other BD GUIs: never allow dragging into the menu area.
        if (touchesTop) event.setCancelled(true);
    }

    /**
     * Prevents a dream item left on the cursor when a BD GUI closes from being dropped
     * into the world (which would bypass the no-drop protection). Returns it to the
     * inventory instead.
     */
    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof BdGuiHolder)) return;
        if (!(event.getPlayer() instanceof Player player)) return;
        ItemStack cursor = player.getItemOnCursor();
        if (isDreamItem(cursor)) {
            player.setItemOnCursor(null);
            player.getInventory().addItem(cursor); // leftover (if full) is fine — blocks are infinite
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Main menu
    // ──────────────────────────────────────────────────────────────

    private void handleMainMenuClick(Player player, int slot) {
        PlayerService service = serviceManager.getService(player.getUniqueId());

        if (service == null) {
            // No service — buy options (routed through a confirmation dialog so a
            // misclick can't spend 50k on the spot)
            switch (slot) {
                case 11 -> openGuiNextTick(player,
                        () -> mainMenuGui.openConfirm(player, ServiceTier.CREATIVE));
                case 15 -> openGuiNextTick(player,
                        () -> mainMenuGui.openConfirm(player, ServiceTier.FLY_ONLY));
                case 49 -> player.closeInventory();
            }
            return;
        }

        if (service.getTier() == ServiceTier.CREATIVE) {
            // Recent-blocks quick grid (only while ACTIVE)
            if (service.getState() == ServiceState.ACTIVE && isRecentSlot(slot)) {
                giveFromSlot(player, slot);
                return;
            }
            switch (slot) {
                case 11 -> openGuiNextTick(player, () -> blockPickerGui.open(player));
                case 15 -> {
                    player.closeInventory();
                    if (service.getState() == ServiceState.ACTIVE) serviceManager.pauseService(player);
                    else serviceManager.resumeService(player);
                }
                case 48 -> {
                    player.closeInventory();
                    serviceManager.cancelService(player);
                }
                case 49 -> player.closeInventory();
            }
        } else {
            // Fly-only
            switch (slot) {
                case 13 -> {
                    player.closeInventory();
                    if (service.getState() == ServiceState.ACTIVE) serviceManager.pauseService(player);
                    else serviceManager.resumeService(player);
                }
                case 48 -> {
                    player.closeInventory();
                    serviceManager.cancelService(player);
                }
                case 49 -> player.closeInventory();
            }
        }
    }

    private boolean isRecentSlot(int slot) {
        for (int s : MainMenuGui.RECENT_SLOTS) {
            if (s == slot) return true;
        }
        return false;
    }

    // ──────────────────────────────────────────────────────────────
    // Purchase confirmation
    // ──────────────────────────────────────────────────────────────

    private void handleConfirmClick(Player player, BdGuiHolder holder, int slot) {
        switch (slot) {
            case 11 -> { // Confirm
                player.closeInventory();
                if (holder.getTier() != null) {
                    serviceManager.purchaseService(player, holder.getTier());
                }
            }
            case 15 -> openGuiNextTick(player, () -> mainMenuGui.open(player)); // Go back
        }
    }

    /** Gives the block displayed in the given top-inventory slot (recent grid / picker results). */
    private void giveFromSlot(Player player, int slot) {
        ItemStack item = player.getOpenInventory().getTopInventory().getItem(slot);
        if (item == null || item.getType() == Material.AIR
                || item.getType() == Material.GRAY_STAINED_GLASS_PANE) return;
        if (!serviceManager.giveDreamBlock(player, item.getType())) {
            // Service ended/paused while this GUI stayed open — say so instead of
            // silently ignoring the click.
            lang.send(player, "service-not-active");
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Block picker (categories + search + trash)
    // ──────────────────────────────────────────────────────────────

    private void handlePickerClick(InventoryClickEvent event, Player player, boolean clickedTop) {
        if (!clickedTop) {
            // Clicked outside the window (would drop the cursor into the world) — block,
            // so a picked-up dream item can't be dropped this way.
            if (event.getClickedInventory() == null) {
                event.setCancelled(true);
                return;
            }
            // Clicked in the player's own inventory while the picker is open.
            if (event.isShiftClick()) {
                // Never shove items up into the menu. Shift-clicking a dream block instead
                // deletes that stack (a quick "delete one" alongside drag-to-trash).
                event.setCancelled(true);
                ItemStack current = event.getCurrentItem();
                if (isDreamItem(current) && !serviceManager.isMenuItem(current)) {
                    event.setCurrentItem(null);
                    lang.send(player, "item-deleted");
                }
                return;
            }
            // A drop-key press (Q / Ctrl+Q) over the player's own inventory drops the item
            // straight into the world as an InventoryClickEvent (no PlayerDropItemEvent fires),
            // which would sidestep the no-drop protection for dream items. Block it.
            if (event.getClick() == ClickType.DROP || event.getClick() == ClickType.CONTROL_DROP) {
                if (isDreamItem(event.getCurrentItem())) {
                    event.setCancelled(true);
                    lang.send(player, "item-cannot-drop");
                }
                return;
            }
            // Normal click — allow, so a dream stack can be picked onto the cursor and
            // dropped on the trash slot.
            return;
        }

        event.setCancelled(true);
        int slot = event.getRawSlot();
        BlockCategory[] categories = BlockCategory.values();

        if (slot == BlockPickerGui.TRASH_SLOT) {
            handleTrashClick(event, player);
        } else if (slot == BlockPickerGui.SEARCH_SLOT) {
            startSearch(player);
        } else if (slot == BlockPickerGui.CLOSE_SLOT) {
            player.closeInventory();
        } else if (slot == BlockPickerGui.BACK_SLOT) {
            if (isDreamItem(event.getCursor())) return; // not while carrying an item
            openGuiNextTick(player, () -> mainMenuGui.open(player));
        } else if (slot >= 0 && slot < categories.length) {
            // Don't switch menus while carrying an item on the cursor.
            if (isDreamItem(event.getCursor())) return;
            BlockCategory selected = categories[slot];
            openGuiNextTick(player, () -> categoryGui.open(player, selected, 0));
        }
    }

    /**
     * Trash slot: delete the dream item on the cursor (single), or shift-click to
     * delete every dream block in the inventory (all).
     */
    private void handleTrashClick(InventoryClickEvent event, Player player) {
        if (event.isShiftClick()) {
            int removed = serviceManager.clearDreamBlocks(player);
            if (removed > 0) {
                lang.send(player, "items-deleted-all", "{count}", String.valueOf(removed));
            }
            return;
        }
        ItemStack cursor = event.getCursor();
        if (isDreamItem(cursor) && !serviceManager.isMenuItem(cursor)) {
            player.setItemOnCursor(null);
            lang.send(player, "item-deleted");
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Category view
    // ──────────────────────────────────────────────────────────────

    private void handleCategoryClick(Player player, BdGuiHolder holder, int slot) {
        BlockCategory category = holder.getCategory();
        int page = holder.getPage();

        if (slot >= 0 && slot < 45) {
            giveFromSlot(player, slot);
        } else if (slot == 45 && page > 0) {
            openGuiNextTick(player, () -> categoryGui.open(player, category, page - 1));
        } else if (slot == 49) {
            openGuiNextTick(player, () -> blockPickerGui.open(player));
        } else if (slot == 53) {
            openGuiNextTick(player, () -> categoryGui.open(player, category, page + 1));
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Search results view
    // ──────────────────────────────────────────────────────────────

    private void handleSearchClick(Player player, BdGuiHolder holder, int slot) {
        int page = holder.getPage();
        List<Material> results = holder.getResults();
        String query = holder.getQuery();

        if (slot >= 0 && slot < 45) {
            giveFromSlot(player, slot);
        } else if (slot == 45 && page > 0) {
            openGuiNextTick(player, () -> searchGui.open(player, query, results, page - 1));
        } else if (slot == 49) {
            openGuiNextTick(player, () -> blockPickerGui.open(player));
        } else if (slot == 53) {
            openGuiNextTick(player, () -> searchGui.open(player, query, results, page + 1));
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Chat search flow (driven by SearchInputListener)
    // ──────────────────────────────────────────────────────────────

    /** Begins a chat search: closes the GUI and waits for the player's next message. */
    public void startSearch(Player player) {
        PlayerService service = serviceManager.getService(player.getUniqueId());
        if (service == null || !service.getTier().includesBlocks()
                || service.getState() != ServiceState.ACTIVE) {
            lang.send(player, "service-not-active");
            return;
        }
        awaitingSearch.add(player.getUniqueId());
        player.closeInventory();
        lang.send(player, "search-prompt");
    }

    public boolean isAwaitingSearch(UUID uuid) {
        return awaitingSearch.contains(uuid);
    }

    public void cancelAwaitingSearch(UUID uuid) {
        awaitingSearch.remove(uuid);
    }

    /** Handles the captured chat line (already hopped to the main thread). */
    public void handleSearchInput(Player player, String raw) {
        awaitingSearch.remove(player.getUniqueId());
        String query = raw == null ? "" : raw.trim();
        if (query.isEmpty() || query.equalsIgnoreCase("cancel")) {
            lang.send(player, "search-cancelled");
            return;
        }
        openSearchResults(player, query);
    }

    /** Filters blocks by query and opens the results GUI (also used by /builder search). */
    public void openSearchResults(Player player, String query) {
        PlayerService service = serviceManager.getService(player.getUniqueId());
        if (service == null || !service.getTier().includesBlocks()
                || service.getState() != ServiceState.ACTIVE) {
            lang.send(player, "service-not-active");
            return;
        }
        // The query is raw player text that ends up inside MiniMessage strings (the GUI
        // title and the no-results message), so strip tag delimiters to prevent a player
        // from injecting colour/format tags, and cap its length.
        String safe = sanitizeQuery(query);
        List<Material> results = BlockCategory.search(safe);
        if (results.isEmpty()) {
            lang.send(player, "search-no-results", "{query}", safe);
            return;
        }
        searchGui.open(player, safe, results, 0);
    }

    private static String sanitizeQuery(String q) {
        String s = q.replace("<", "").replace(">", "").trim();
        return s.length() > 30 ? s.substring(0, 30) : s;
    }

    // ──────────────────────────────────────────────────────────────
    // Utility
    // ──────────────────────────────────────────────────────────────

    /**
     * Opens a GUI on the next server tick to avoid racing Bukkit's own post-click
     * inventory handling (which otherwise makes the new menu fail to appear).
     */
    private void openGuiNextTick(Player player, Runnable open) {
        plugin.getServer().getScheduler().runTask(plugin, () -> {
            if (player.isOnline()) open.run();
        });
    }

    private boolean isDreamItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(dreamItemKey, PersistentDataType.BYTE);
    }
}
