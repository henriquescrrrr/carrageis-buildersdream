package pt.henrique.buildersdream.config;

import org.bukkit.configuration.file.FileConfiguration;
import pt.henrique.buildersdream.model.ServiceTier;

import java.util.List;

/**
 * Reads and provides typed access to all values from config.yml.
 * <p>
 * This class is immutable after construction — call {@link #reload(FileConfiguration)}
 * to update values from a new config snapshot.
 */
public class ConfigManager {

    // ─── General ───
    private String language;
    private boolean debug;

    // ─── Economy ───
    private String economyMode;
    private List<String> economyPriority;

    // ─── Service: Creative ───
    private boolean creativeEnabled;
    private double creativeCost;
    private int creativeDurationHours;
    private int creativeMaxPauses;
    private int creativeHasteLevel;

    // ─── Service: Fly-Only ───
    private boolean flyOnlyEnabled;
    private double flyOnlyCost;
    private int flyOnlyDurationHours;
    private int flyOnlyMaxPauses;

    // ─── Combat ───
    private int combatCleanPeriodSeconds;
    private boolean cancelCombatFallDamage;
    private int combatTagSeconds;
    private boolean mobCombatDisablesFly;
    private boolean hostileMobsIgnoreBuilders;

    // ─── Blocks ───
    private boolean suppressAllDrops;
    private boolean infiniteBlocks;
    private boolean pickBlockEnabled;

    // ─── GUI ───
    private String pickerTitle;
    private String menuTitle;
    private int itemsPerPage;

    // ─── Cleanup ───
    private boolean cleanEnderChest;

    // ─── Storage ───
    private String databaseFile;

    /**
     * Constructs the ConfigManager and loads all values from the given config.
     *
     * @param config the FileConfiguration to read from
     */
    public ConfigManager(FileConfiguration config) {
        reload(config);
    }

    /**
     * Reloads all configuration values from the given FileConfiguration.
     * Called on startup and when an admin runs /builder reload.
     *
     * @param config the FileConfiguration to read from
     */
    public void reload(FileConfiguration config) {
        // General
        this.language = config.getString("language", "pt_PT");
        this.debug = config.getBoolean("debug", false);

        // Economy
        this.economyMode = config.getString("economy.mode", "auto");
        this.economyPriority = config.getStringList("economy.priority");
        if (economyPriority.isEmpty()) {
            economyPriority = List.of("MultiBank", "Vault");
        }

        // Creative tier
        this.creativeEnabled = config.getBoolean("services.creative.enabled", true);
        this.creativeCost = config.getDouble("services.creative.cost", 50000.0);
        this.creativeDurationHours = config.getInt("services.creative.duration-hours", 3);
        this.creativeMaxPauses = config.getInt("services.creative.max-pauses", 3);
        this.creativeHasteLevel = config.getInt("services.creative.haste-level", 70);

        // Fly-only tier
        this.flyOnlyEnabled = config.getBoolean("services.fly-only.enabled", true);
        this.flyOnlyCost = config.getDouble("services.fly-only.cost", 15000.0);
        this.flyOnlyDurationHours = config.getInt("services.fly-only.duration-hours", 3);
        this.flyOnlyMaxPauses = config.getInt("services.fly-only.max-pauses", 3);

        // Combat
        this.combatCleanPeriodSeconds = config.getInt("combat.clean-period-seconds", 60);
        this.cancelCombatFallDamage = config.getBoolean("combat.cancel-combat-fall-damage", true);
        this.combatTagSeconds = config.getInt("combat.tag-seconds", 10);
        this.mobCombatDisablesFly = config.getBoolean("combat.mob-combat-disables-fly", false);
        this.hostileMobsIgnoreBuilders = config.getBoolean("combat.hostile-mobs-ignore-builders", true);

        // Blocks
        this.suppressAllDrops = config.getBoolean("blocks.suppress-all-drops", true);
        this.infiniteBlocks = config.getBoolean("blocks.infinite-blocks", true);
        this.pickBlockEnabled = config.getBoolean("blocks.pick-block", true);

        // GUI
        this.pickerTitle = config.getString("gui.picker-title", "<dark_gray>✧ Builder's Blocks");
        this.menuTitle = config.getString("gui.menu-title", "<dark_gray>✧ Builder's Dream");
        // The category GUI has exactly 45 block slots (rows 0-4; row 5 is navigation).
        // Clamp to [1, 45] so a misconfigured value can't divide-by-zero when paginating
        // or overflow the inventory when filling slots.
        this.itemsPerPage = config.getInt("gui.items-per-page", 45);
        if (this.itemsPerPage < 1 || this.itemsPerPage > 45) {
            this.itemsPerPage = 45;
        }

        // Cleanup — death/join stripping is intentionally NOT configurable (see config.yml)
        this.cleanEnderChest = config.getBoolean("cleanup.clean-ender-chest", true);

        // Storage
        this.databaseFile = config.getString("storage.database", "buildersdream.db");
    }

    // ──────────────────────────────────────────────────────────────
    // Tier-specific accessors
    // ──────────────────────────────────────────────────────────────

    /**
     * Checks if the given tier is enabled in config.
     */
    public boolean isTierEnabled(ServiceTier tier) {
        return switch (tier) {
            case CREATIVE -> creativeEnabled;
            case FLY_ONLY -> flyOnlyEnabled;
        };
    }

    /**
     * Gets the cost for the given tier.
     */
    public double getTierCost(ServiceTier tier) {
        return switch (tier) {
            case CREATIVE -> creativeCost;
            case FLY_ONLY -> flyOnlyCost;
        };
    }

    /**
     * Gets the duration (in hours) for the given tier.
     */
    public int getTierDurationHours(ServiceTier tier) {
        return switch (tier) {
            case CREATIVE -> creativeDurationHours;
            case FLY_ONLY -> flyOnlyDurationHours;
        };
    }

    /**
     * Gets the duration (in milliseconds) for the given tier.
     */
    public long getTierDurationMs(ServiceTier tier) {
        return getTierDurationHours(tier) * 3600_000L;
    }

    /**
     * Gets the max number of manual pauses for the given tier.
     */
    public int getTierMaxPauses(ServiceTier tier) {
        return switch (tier) {
            case CREATIVE -> creativeMaxPauses;
            case FLY_ONLY -> flyOnlyMaxPauses;
        };
    }

    // ──────────────────────────────────────────────────────────────
    // General getters
    // ──────────────────────────────────────────────────────────────

    public String getLanguage()                 { return language; }
    public boolean isDebug()                    { return debug; }
    public String getEconomyMode()              { return economyMode; }
    public List<String> getEconomyPriority()    { return economyPriority; }
    public int getHasteLevel()                  { return creativeHasteLevel; }
    public int getCombatCleanPeriodSeconds()     { return combatCleanPeriodSeconds; }
    public boolean isCancelCombatFallDamage()    { return cancelCombatFallDamage; }
    public int getCombatTagSeconds()             { return combatTagSeconds; }
    public boolean isMobCombatDisablesFly()      { return mobCombatDisablesFly; }
    public boolean isHostileMobsIgnoreBuilders() { return hostileMobsIgnoreBuilders; }
    public boolean isSuppressAllDrops()          { return suppressAllDrops; }
    public boolean isInfiniteBlocks()            { return infiniteBlocks; }
    public boolean isPickBlockEnabled()          { return pickBlockEnabled; }
    public String getPickerTitle()               { return pickerTitle; }
    public String getMenuTitle()                 { return menuTitle; }
    public int getItemsPerPage()                 { return itemsPerPage; }
    public boolean isCleanEnderChest()           { return cleanEnderChest; }
    public String getDatabaseFile()              { return databaseFile; }
}

