package pt.henrique.buildersdream.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.manager.RecentBlocksManager;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.BlockCategory;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;
import pt.henrique.buildersdream.model.ServiceTier;
import pt.henrique.buildersdream.util.Money;

import java.util.List;

/**
 * The main menu GUI for BuildersDream.
 * <p>
 * Shows different layouts depending on the player's service state:
 * <ul>
 *   <li>No service → buy options (Creative / Fly-Only)</li>
 *   <li>Active CREATIVE → status, block picker, pause/resume, cancel, recent-blocks grid</li>
 *   <li>Active FLY_ONLY → status, pause/resume, cancel</li>
 * </ul>
 * <p>
 * 6 rows (54 slots).
 */
public class MainMenuGui {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    /**
     * Slots for the recent-blocks quick-access grid: a 5-wide × 2-tall block centered
     * in the middle of the menu (rows 2-3, columns 2-6).
     */
    public static final int[] RECENT_SLOTS = {20, 21, 22, 23, 24, 29, 30, 31, 32, 33};

    private final ConfigManager config;
    private final LangManager lang;
    private final ServiceManager serviceManager;
    private final RecentBlocksManager recentBlocks;

    public MainMenuGui(ConfigManager config, LangManager lang, ServiceManager serviceManager,
                       RecentBlocksManager recentBlocks) {
        this.config = config;
        this.lang = lang;
        this.serviceManager = serviceManager;
        this.recentBlocks = recentBlocks;
    }

    /**
     * Opens the main menu for a player.
     *
     * @param player the player to open the GUI for
     */
    public void open(Player player) {
        BdGuiHolder holder = BdGuiHolder.main();
        Inventory inv = Bukkit.createInventory(holder, 54,
                MINI.deserialize(lang.getRaw(player, "gui-menu-title")));
        holder.setInventory(inv);

        PlayerService service = serviceManager.getService(player.getUniqueId());

        // Fill with filler glass
        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 54; i++) {
            inv.setItem(i, filler);
        }

        if (service == null) {
            // ─── No active service: show buy options ───
            buildNoPurchaseLayout(inv, player);
        } else if (service.getTier() == ServiceTier.CREATIVE) {
            // ─── Active creative service ───
            buildCreativeLayout(inv, player, service);
        } else {
            // ─── Active fly-only service ───
            buildFlyOnlyLayout(inv, player, service);
        }

        // Close button — always at slot 49 (row 5, col 4)
        inv.setItem(49, createItem(Material.BARRIER,
                lang.getRaw(player, "gui-close")));

        player.openInventory(inv);
    }

    // ──────────────────────────────────────────────────────────────
    // Layout builders
    // ──────────────────────────────────────────────────────────────

    /**
     * Layout when the player has no active service — shows buy options.
     */
    private void buildNoPurchaseLayout(Inventory inv, Player player) {
        // Buy Creative — slot 11 (row 1, col 2)
        String creativeDuration = config.getTierDurationHours(ServiceTier.CREATIVE) + "h";
        String creativeCost = Money.format(config.getTierCost(ServiceTier.CREATIVE));
        inv.setItem(11, createItemWithLore(Material.DIAMOND_PICKAXE,
                lang.getRaw(player, "gui-creative-buy"),
                lang.getRaw(player, "gui-creative-buy-lore",
                        "{duration}", creativeDuration, "{price}", creativeCost)));

        // Buy Fly-Only — slot 15 (row 1, col 6)
        String flyDuration = config.getTierDurationHours(ServiceTier.FLY_ONLY) + "h";
        String flyCost = Money.format(config.getTierCost(ServiceTier.FLY_ONLY));
        inv.setItem(15, createItemWithLore(Material.FEATHER,
                lang.getRaw(player, "gui-fly-buy"),
                lang.getRaw(player, "gui-fly-buy-lore",
                        "{duration}", flyDuration, "{price}", flyCost)));
    }

    /**
     * Opens the purchase-confirmation dialog for a tier — a 50k service should never
     * be bought by a stray click on the buy button.
     *
     * @param player the player
     * @param tier   the tier they are about to purchase
     */
    public void openConfirm(Player player, ServiceTier tier) {
        BdGuiHolder holder = BdGuiHolder.confirm(tier);
        Inventory inv = Bukkit.createInventory(holder, 27,
                MINI.deserialize(lang.getRaw(player, "gui-confirm-title")));
        holder.setInventory(inv);

        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, filler);
        }

        String tierName = lang.getRaw(player,
                tier == ServiceTier.CREATIVE ? "tier-creative" : "tier-fly-only");
        String duration = config.getTierDurationHours(tier) + "h";
        String price = Money.format(config.getTierCost(tier));

        // What's being bought — slot 13 (center)
        inv.setItem(13, createItemWithLore(
                tier == ServiceTier.CREATIVE ? Material.DIAMOND_PICKAXE : Material.FEATHER,
                "<white>" + tierName,
                lang.getRaw(player, "gui-confirm-info-lore",
                        "{duration}", duration, "{price}", price)));

        // Confirm — slot 11
        inv.setItem(11, createItemWithLore(Material.LIME_WOOL,
                lang.getRaw(player, "gui-confirm-yes"),
                lang.getRaw(player, "gui-confirm-yes-lore",
                        "{tier}", tierName, "{price}", price)));

        // Go back — slot 15
        inv.setItem(15, createItemWithLore(Material.RED_WOOL,
                lang.getRaw(player, "gui-confirm-no"),
                lang.getRaw(player, "gui-confirm-no-lore")));

        player.openInventory(inv);
    }

    /**
     * Layout when the player has an active CREATIVE service.
     */
    private void buildCreativeLayout(Inventory inv, Player player, PlayerService service) {
        int maxPauses = config.getTierMaxPauses(service.getTier());

        // Status info — slot 4 (row 0, col 4)
        String tierName = lang.getRaw(player, "tier-creative");
        String stateName = lang.getRaw(player,
                service.getState() == ServiceState.ACTIVE ? "state-active" : "state-paused");
        inv.setItem(4, createItemWithLore(Material.BOOK,
                lang.getRaw(player, "gui-status"),
                lang.getRaw(player, "gui-status-lore",
                        "{tier}", tierName,
                        "{remaining}", service.getRemainingFormatted(),
                        "{pauses_used}", String.valueOf(service.getPausesUsed()),
                        "{pauses_max}", String.valueOf(maxPauses),
                        "{state}", stateName)));

        // Open Blocks — slot 11 (row 1, col 2)
        inv.setItem(11, createItemWithLore(Material.BRICKS,
                lang.getRaw(player, "gui-open-blocks"),
                lang.getRaw(player, "gui-open-blocks-lore")));

        // Pause/Resume — slot 15 (row 1, col 6)
        if (service.getState() == ServiceState.ACTIVE) {
            inv.setItem(15, createItemWithLore(Material.CLOCK,
                    lang.getRaw(player, "gui-pause"),
                    lang.getRaw(player, "gui-pause-lore",
                            "{pauses}", String.valueOf(maxPauses - service.getPausesUsed()),
                            "{remaining}", service.getRemainingFormatted())));
        } else {
            inv.setItem(15, createItemWithLore(Material.LIME_DYE,
                    lang.getRaw(player, "gui-resume"),
                    lang.getRaw(player, "gui-resume-lore",
                            "{remaining}", service.getRemainingFormatted())));
        }

        // Recent-blocks quick-access grid (only meaningful while ACTIVE)
        if (service.getState() == ServiceState.ACTIVE && !renderRecentBlocks(inv, player)) {
            // Nothing picked yet — tell the player what this area is for
            inv.setItem(22, createItemWithLore(Material.MAP,
                    lang.getRaw(player, "gui-recent-empty"),
                    lang.getRaw(player, "gui-recent-empty-lore")));
        }

        // Cancel — slot 48 (row 5, col 3)
        inv.setItem(48, createItemWithLore(Material.RED_DYE,
                lang.getRaw(player, "gui-cancel"),
                lang.getRaw(player, "gui-cancel-lore")));
    }

    /**
     * Layout when the player has an active FLY_ONLY service.
     */
    private void buildFlyOnlyLayout(Inventory inv, Player player, PlayerService service) {
        int maxPauses = config.getTierMaxPauses(service.getTier());

        // Status info — slot 4 (row 0, col 4)
        String tierName = lang.getRaw(player, "tier-fly-only");
        String stateName = lang.getRaw(player,
                service.getState() == ServiceState.ACTIVE ? "state-active" : "state-paused");
        inv.setItem(4, createItemWithLore(Material.BOOK,
                lang.getRaw(player, "gui-status"),
                lang.getRaw(player, "gui-status-lore",
                        "{tier}", tierName,
                        "{remaining}", service.getRemainingFormatted(),
                        "{pauses_used}", String.valueOf(service.getPausesUsed()),
                        "{pauses_max}", String.valueOf(maxPauses),
                        "{state}", stateName)));

        // Pause/Resume — slot 13 (row 1, col 4)
        if (service.getState() == ServiceState.ACTIVE) {
            inv.setItem(13, createItemWithLore(Material.CLOCK,
                    lang.getRaw(player, "gui-pause"),
                    lang.getRaw(player, "gui-pause-lore",
                            "{pauses}", String.valueOf(maxPauses - service.getPausesUsed()),
                            "{remaining}", service.getRemainingFormatted())));
        } else {
            inv.setItem(13, createItemWithLore(Material.LIME_DYE,
                    lang.getRaw(player, "gui-resume"),
                    lang.getRaw(player, "gui-resume-lore",
                            "{remaining}", service.getRemainingFormatted())));
        }

        // Cancel — slot 48 (row 5, col 3)
        inv.setItem(48, createItemWithLore(Material.RED_DYE,
                lang.getRaw(player, "gui-cancel"),
                lang.getRaw(player, "gui-cancel-lore")));
    }

    /**
     * Renders the player's recently-picked blocks into the centered 5×2 grid.
     * Empty slots are left as filler. Each block is clickable (handled in GuiListener)
     * to hand the player that block again.
     *
     * @return true if at least one recent block was rendered
     */
    private boolean renderRecentBlocks(Inventory inv, Player player) {
        List<Material> recent = recentBlocks.getRecent(player.getUniqueId());
        boolean rendered = false;
        for (int i = 0; i < RECENT_SLOTS.length && i < recent.size(); i++) {
            Material mat = recent.get(i);
            if (!mat.isItem()) continue;
            try {
                ItemStack item = new ItemStack(mat);
                ItemMeta meta = item.getItemMeta();
                meta.displayName(MINI.deserialize("<white>" + BlockCategory.displayName(mat))
                        .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                List<Component> lore = java.util.Arrays.stream(
                                lang.getRaw(player, "gui-recent-lore").split("\\\\n|\\n"))
                        .map(line -> MINI.deserialize(line)
                                .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false))
                        .toList();
                meta.lore(lore);
                item.setItemMeta(meta);
                inv.setItem(RECENT_SLOTS[i], item);
                rendered = true;
            } catch (IllegalArgumentException ignored) {
                // skip invalid materials
            }
        }
        return rendered;
    }

    // ──────────────────────────────────────────────────────────────
    // Item creation helpers
    // ──────────────────────────────────────────────────────────────

    private ItemStack createItem(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(MINI.deserialize(name));
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createItemWithLore(Material material, String name, String loreRaw) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(MINI.deserialize(name));
        // Split lore by \n and parse each line
        List<net.kyori.adventure.text.Component> lore = java.util.Arrays.stream(loreRaw.split("\\\\n|\\n"))
                .map(MINI::deserialize)
                .toList();
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }
}
