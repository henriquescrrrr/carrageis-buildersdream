package pt.henrique.buildersdream.gui;

import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import pt.henrique.buildersdream.model.BlockCategory;
import pt.henrique.buildersdream.model.ServiceTier;

import java.util.List;

/**
 * Custom {@link InventoryHolder} that tags every BuildersDream GUI and carries
 * its context.
 * <p>
 * Using a holder instead of parsing the inventory title makes GUI routing robust:
 * {@link GuiListener} and {@link pt.henrique.buildersdream.listener.ItemProtectionListener}
 * detect our menus with a single {@code getHolder() instanceof BdGuiHolder} check
 * and read the category / page / search context straight off the holder, instead of
 * reverse-engineering it from a (localized, fragile) title string.
 */
public class BdGuiHolder implements InventoryHolder {

    /** Which BuildersDream menu this inventory is. */
    public enum Type { MAIN, PICKER, CATEGORY, SEARCH, CONFIRM }

    private final Type type;

    // ─── CATEGORY context ───
    private final BlockCategory category;

    // ─── CATEGORY / SEARCH context ───
    private final int page;

    // ─── SEARCH context ───
    private final String query;
    private final List<Material> results;

    // ─── CONFIRM context ───
    private final ServiceTier tier;

    /** Set right after the inventory is created (see the GUI builders). */
    private Inventory inventory;

    private BdGuiHolder(Type type, BlockCategory category, int page,
                        String query, List<Material> results, ServiceTier tier) {
        this.type = type;
        this.category = category;
        this.page = page;
        this.query = query;
        this.results = results;
        this.tier = tier;
    }

    // ──────────────────────────────────────────────────────────────
    // Factory helpers
    // ──────────────────────────────────────────────────────────────

    public static BdGuiHolder main() {
        return new BdGuiHolder(Type.MAIN, null, 0, null, null, null);
    }

    public static BdGuiHolder picker() {
        return new BdGuiHolder(Type.PICKER, null, 0, null, null, null);
    }

    public static BdGuiHolder category(BlockCategory category, int page) {
        return new BdGuiHolder(Type.CATEGORY, category, page, null, null, null);
    }

    public static BdGuiHolder search(String query, int page, List<Material> results) {
        return new BdGuiHolder(Type.SEARCH, null, page, query, results, null);
    }

    public static BdGuiHolder confirm(ServiceTier tier) {
        return new BdGuiHolder(Type.CONFIRM, null, 0, null, null, tier);
    }

    // ──────────────────────────────────────────────────────────────
    // Accessors
    // ──────────────────────────────────────────────────────────────

    public Type getType()              { return type; }
    public BlockCategory getCategory() { return category; }
    public int getPage()               { return page; }
    public String getQuery()           { return query; }
    public List<Material> getResults() { return results; }
    public ServiceTier getTier()       { return tier; }

    void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }
}
