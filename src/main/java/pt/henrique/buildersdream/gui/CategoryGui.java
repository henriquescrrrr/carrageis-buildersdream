package pt.henrique.buildersdream.gui;

import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.model.BlockCategory;

import java.util.List;

/**
 * Paginated GUI showing blocks within a specific category.
 * <p>
 * Rows 0-4 (slots 0-44): block items, up to 45 per page.
 * Row 5 (slots 45-53): navigation — [PREV] [filler x3] [BACK] [filler x3] [NEXT]
 * <p>
 * Clicking a block hands the player an infinite, dream-tagged stack (handled in
 * {@link GuiListener}). The open category and page travel with the inventory via
 * {@link BdGuiHolder} so the click handler never has to parse the title.
 */
public class CategoryGui {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final ConfigManager config;
    private final LangManager lang;
    private final NamespacedKey dreamItemKey;

    public CategoryGui(ConfigManager config, LangManager lang, NamespacedKey dreamItemKey) {
        this.config = config;
        this.lang = lang;
        this.dreamItemKey = dreamItemKey;
    }

    /**
     * Opens a category page for a player.
     *
     * @param player   the player
     * @param category the block category to display
     * @param page     the page number (0-based)
     */
    public void open(Player player, BlockCategory category, int page) {
        List<Material> blocks = category.getBlocks();
        int perPage = config.getItemsPerPage();
        int maxPage = Math.max(0, (blocks.size() - 1) / perPage);
        page = Math.max(0, Math.min(page, maxPage));

        String title = lang.getRaw(player, category.getLangKey());
        BdGuiHolder holder = BdGuiHolder.category(category, page);
        Inventory inv = Bukkit.createInventory(holder, 54,
                MINI.deserialize(title + " <dark_gray>(" + (page + 1) + "/" + (maxPage + 1) + ")"));
        holder.setInventory(inv);

        // Fill row 5 with filler
        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 45; i < 54; i++) {
            inv.setItem(i, filler);
        }

        // Populate block items (rows 0-4)
        int start = page * perPage;
        int end = Math.min(start + perPage, blocks.size());
        int slot = 0;
        for (int i = start; i < end; i++) {
            Material mat = blocks.get(i);
            if (!mat.isItem()) continue; // safety: skip non-item materials
            try {
                ItemStack item = new ItemStack(mat);
                ItemMeta meta = item.getItemMeta();
                // Tag as dream item
                meta.getPersistentDataContainer().set(dreamItemKey, PersistentDataType.BYTE, (byte) 1);
                // Set display name to the material's nice name
                meta.displayName(MINI.deserialize("<white>" + BlockCategory.displayName(mat)));
                item.setItemMeta(meta);
                inv.setItem(slot++, item);
            } catch (IllegalArgumentException e) {
                // Skip invalid materials silently
            }
        }

        // Navigation — row 5
        // Previous page — slot 45
        if (page > 0) {
            inv.setItem(45, createItem(Material.ARROW,
                    lang.getRaw(player, "gui-prev-page")));
        }

        // Back button — slot 49
        inv.setItem(49, createItem(Material.DARK_OAK_DOOR,
                lang.getRaw(player, "gui-back")));

        // Next page — slot 53
        if (page < maxPage) {
            inv.setItem(53, createItem(Material.ARROW,
                    lang.getRaw(player, "gui-next-page")));
        }

        player.openInventory(inv);
    }

    // ──────────────────────────────────────────────────────────────
    // Helpers
    // ──────────────────────────────────────────────────────────────

    private ItemStack createItem(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(MINI.deserialize(name));
        item.setItemMeta(meta);
        return item;
    }
}
