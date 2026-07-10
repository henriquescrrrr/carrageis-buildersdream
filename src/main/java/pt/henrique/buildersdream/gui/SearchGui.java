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
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.model.BlockCategory;

import java.util.List;

/**
 * Paginated GUI showing the results of a chat block-search — the equivalent of
 * creative mode's search tab.
 * <p>
 * Layout mirrors {@link CategoryGui}: rows 0-4 hold up to 45 result items, row 5
 * is navigation. The query and the full result list ride along on the
 * {@link BdGuiHolder} so paging never re-runs the search.
 */
public class SearchGui {

    private static final MiniMessage MINI = MiniMessage.miniMessage();
    private static final int PER_PAGE = 45;

    private final LangManager lang;
    private final NamespacedKey dreamItemKey;

    public SearchGui(LangManager lang, NamespacedKey dreamItemKey) {
        this.lang = lang;
        this.dreamItemKey = dreamItemKey;
    }

    /**
     * Opens a page of search results.
     *
     * @param player  the player
     * @param query   the original query (for the title)
     * @param results the full, pre-filtered result list
     * @param page    the 0-based page
     */
    public void open(Player player, String query, List<Material> results, int page) {
        int maxPage = Math.max(0, (results.size() - 1) / PER_PAGE);
        page = Math.max(0, Math.min(page, maxPage));

        BdGuiHolder holder = BdGuiHolder.search(query, page, results);
        String title = lang.getRaw(player, "gui-search-title", "{query}", query);
        Inventory inv = Bukkit.createInventory(holder, 54,
                MINI.deserialize(title + " <dark_gray>(" + (page + 1) + "/" + (maxPage + 1) + ")"));
        holder.setInventory(inv);

        // Navigation row filler
        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 45; i < 54; i++) {
            inv.setItem(i, filler);
        }

        // Result items
        int start = page * PER_PAGE;
        int end = Math.min(start + PER_PAGE, results.size());
        int slot = 0;
        for (int i = start; i < end; i++) {
            Material mat = results.get(i);
            if (!mat.isItem()) continue;
            try {
                ItemStack item = new ItemStack(mat);
                ItemMeta meta = item.getItemMeta();
                meta.getPersistentDataContainer().set(dreamItemKey, PersistentDataType.BYTE, (byte) 1);
                meta.displayName(MINI.deserialize("<white>" + BlockCategory.displayName(mat)));
                item.setItemMeta(meta);
                inv.setItem(slot++, item);
            } catch (IllegalArgumentException ignored) {
                // skip invalid materials
            }
        }

        // Navigation
        if (page > 0) {
            inv.setItem(45, createItem(Material.ARROW, lang.getRaw(player, "gui-prev-page")));
        }
        inv.setItem(49, createItem(Material.DARK_OAK_DOOR, lang.getRaw(player, "gui-back")));
        if (page < maxPage) {
            inv.setItem(53, createItem(Material.ARROW, lang.getRaw(player, "gui-next-page")));
        }

        player.openInventory(inv);
    }

    private ItemStack createItem(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(MINI.deserialize(name));
        item.setItemMeta(meta);
        return item;
    }
}
