package pt.henrique.buildersdream.gui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.model.BlockCategory;

import java.util.Arrays;
import java.util.List;

/**
 * The block category picker GUI.
 * <p>
 * Shows all available block categories as icons. Clicking a category opens the
 * {@link CategoryGui}. The bottom control row also exposes a chat-search button and
 * a creative-style delete (trash) slot.
 * <p>
 * 3 rows (27 slots).
 */
public class BlockPickerGui {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final LangManager lang;

    /** Bottom control-row slots. */
    public static final int BACK_SLOT = 18;
    public static final int SEARCH_SLOT = 20;
    public static final int CLOSE_SLOT = 22;
    public static final int TRASH_SLOT = 24;

    public BlockPickerGui(LangManager lang) {
        this.lang = lang;
    }

    /**
     * Opens the block category picker for a player.
     *
     * @param player the player
     */
    public void open(Player player) {
        BdGuiHolder holder = BdGuiHolder.picker();
        Inventory inv = Bukkit.createInventory(holder, 27,
                MINI.deserialize(lang.getRaw(player, "gui-picker-title")));
        holder.setInventory(inv);

        // Fill with filler
        ItemStack filler = createItem(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 27; i++) {
            inv.setItem(i, filler);
        }

        // Place category icons (slots 0..n-1)
        BlockCategory[] categories = BlockCategory.values();
        for (int i = 0; i < categories.length && i < 18; i++) {
            BlockCategory cat = categories[i];
            ItemStack icon = createItem(cat.getIcon(), lang.getRaw(player, cat.getLangKey()));
            inv.setItem(i, icon);
        }

        // ── Control row ──
        // Back to the main menu
        inv.setItem(BACK_SLOT, createItem(Material.ARROW,
                lang.getRaw(player, "gui-back")));

        // Search by name (chat)
        inv.setItem(SEARCH_SLOT, createItemWithLore(Material.SPYGLASS,
                lang.getRaw(player, "gui-search"),
                lang.getRaw(player, "gui-search-lore")));

        // Close
        inv.setItem(CLOSE_SLOT, createItem(Material.BARRIER,
                lang.getRaw(player, "gui-close")));

        // Delete / trash slot (creative-style)
        inv.setItem(TRASH_SLOT, createItemWithLore(Material.LAVA_BUCKET,
                lang.getRaw(player, "gui-trash"),
                lang.getRaw(player, "gui-trash-lore")));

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

    private ItemStack createItemWithLore(Material material, String name, String loreRaw) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(MINI.deserialize(name));
        List<Component> lore = Arrays.stream(loreRaw.split("\\\\n|\\n"))
                .map(MINI::deserialize)
                .toList();
        meta.lore(lore);
        item.setItemMeta(meta);
        return item;
    }
}
