package pt.henrique.buildersdream;

import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import pt.henrique.buildersdream.api.BuildersDreamApi;
import pt.henrique.buildersdream.api.BuildersDreamApiImpl;
import pt.henrique.buildersdream.command.BuilderCommand;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.economy.EconomyManager;
import pt.henrique.buildersdream.gui.GuiListener;
import pt.henrique.buildersdream.hook.CombatLogHook;
import pt.henrique.buildersdream.hook.PlayerSettingsHook;
import pt.henrique.buildersdream.listener.*;
import pt.henrique.buildersdream.manager.BlockTracker;
import pt.henrique.buildersdream.manager.RecentBlocksManager;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.BlockCategory;
import pt.henrique.buildersdream.storage.DatabaseManager;

/**
 * BuildersDream — Limited Creative Mode Service Plugin.
 * <p>
 * Lets players purchase a timed "creative-lite" service: building blocks from a GUI,
 * fly, and haste for a configurable duration. Two tiers: Creative (full) and Fly-Only.
 * <p>
 * All items are PDC-tagged and subject to strict anti-exploit protections.
 * All placed blocks are tracked and never drop items.
 *
 * @author Henrique
 */
public class BuildersDream extends JavaPlugin {

    // ─── Managers ───
    private ConfigManager configManager;
    private LangManager langManager;
    private EconomyManager economyManager;
    private DatabaseManager databaseManager;
    private ServiceManager serviceManager;
    private BlockTracker blockTracker;
    private RecentBlocksManager recentBlocksManager;

    // ─── Hooks ───
    private PlayerSettingsHook playerSettingsHook;
    private CombatLogHook combatLogHook;

    // ─── Listeners (kept as fields for cleanup access) ───
    private CombatFlyListener combatFlyListener;

    @Override
    public void onEnable() {
        long start = System.currentTimeMillis();

        // Paper ignores the permissions: block in paper-plugin.yml — register in code.
        registerPermissions();

        // ────────────────────────────────────────────────
        // 1. Save default config
        // ────────────────────────────────────────────────
        saveDefaultConfig();

        // ────────────────────────────────────────────────
        // 2. Configuration
        // ────────────────────────────────────────────────
        configManager = new ConfigManager(getConfig());

        // ────────────────────────────────────────────────
        // 3. Hooks (reflection-based, no hard dependencies)
        // ────────────────────────────────────────────────
        playerSettingsHook = new PlayerSettingsHook();
        playerSettingsHook.init(getLogger());
        playerSettingsHook.registerSettings();

        combatLogHook = new CombatLogHook();
        combatLogHook.init(getLogger());

        // ────────────────────────────────────────────────
        // 4. Language manager (requires PlayerSettings hook)
        // ────────────────────────────────────────────────
        langManager = new LangManager(this, playerSettingsHook);

        // ────────────────────────────────────────────────
        // 5. Economy (MultiBank + Vault dual provider)
        // ────────────────────────────────────────────────
        economyManager = new EconomyManager(this, configManager);

        // ────────────────────────────────────────────────
        // 6. Database (SQLite)
        // ────────────────────────────────────────────────
        databaseManager = new DatabaseManager(getDataFolder(), configManager);

        // ────────────────────────────────────────────────
        // 7. Block tracker (loads from DB into memory)
        // ────────────────────────────────────────────────
        blockTracker = new BlockTracker(databaseManager);
        blockTracker.loadFromDb();
        getLogger().info("[BlockTracker] Loaded " + blockTracker.getTrackedCount() + " tracked block(s).");

        // Pre-compute every category's block list up front (single-threaded, before any
        // player can click) so opening a category never scans the Material registry on
        // the main thread mid-click.
        BlockCategory.warmUp();

        // ────────────────────────────────────────────────
        // 8. Service manager (loads active services, starts tick task)
        // ────────────────────────────────────────────────
        recentBlocksManager = new RecentBlocksManager();
        serviceManager = new ServiceManager(this, configManager, langManager,
                economyManager, databaseManager, blockTracker, playerSettingsHook, recentBlocksManager);
        serviceManager.loadActiveServices();
        serviceManager.startTickTask();

        // ────────────────────────────────────────────────
        // 9. Listeners
        // ────────────────────────────────────────────────
        // Item protection (rules 1-7)
        getServer().getPluginManager().registerEvents(
                new ItemProtectionListener(this, serviceManager, blockTracker, langManager), this);

        // Block protection (rules 9-12 + world catch-alls)
        getServer().getPluginManager().registerEvents(
                new BlockProtectionListener(this, blockTracker), this);

        // Player protection (rule 13 + block tracking + infinite blocks)
        getServer().getPluginManager().registerEvents(
                new PlayerProtectionListener(this, serviceManager, configManager, langManager,
                        blockTracker, serviceManager.getDreamItemKey(), playerSettingsHook), this);

        // Combat fly management (rules 14-16)
        combatFlyListener = new CombatFlyListener(this, serviceManager,
                combatLogHook, configManager, langManager);
        getServer().getPluginManager().registerEvents(combatFlyListener, this);
        combatFlyListener.startCombatCheckTask();
        // Resume/purchase must respect an active combat fly-lock
        serviceManager.setFlyBlockedCheck(combatFlyListener::isFlyBlocked);

        // Hostile mobs ignore builders (creative-style mob apathy)
        MobTargetListener mobTargetListener = new MobTargetListener(serviceManager, configManager);
        getServer().getPluginManager().registerEvents(mobTargetListener, this);
        // Activation/resume must also drop aggro that mobs already hold
        serviceManager.setHostileTargetClearer(mobTargetListener::clearHostileTargets);

        // Creative-parity middle-click pick-block
        getServer().getPluginManager().registerEvents(
                new PickBlockListener(serviceManager, configManager, langManager), this);

        // Service lifecycle (join/quit handling)
        getServer().getPluginManager().registerEvents(
                new ServiceLifecycleListener(this, serviceManager, langManager), this);

        // GUI listener
        GuiListener guiListener = new GuiListener(this, serviceManager, configManager,
                langManager, recentBlocksManager);
        getServer().getPluginManager().registerEvents(guiListener, this);

        // Menu item (hotbar shortcut → block picker)
        getServer().getPluginManager().registerEvents(
                new MenuItemListener(serviceManager, guiListener, langManager), this);

        // Chat capture for the block search feature
        getServer().getPluginManager().registerEvents(
                new SearchInputListener(this, guiListener), this);

        // ────────────────────────────────────────────────
        // 10. Commands (Brigadier via lifecycle API)
        // ────────────────────────────────────────────────
        new BuilderCommand(this, serviceManager, configManager, langManager, guiListener).register();

        // ────────────────────────────────────────────────
        // 11. Public API (register in ServicesManager)
        // ────────────────────────────────────────────────
        BuildersDreamApi api = new BuildersDreamApiImpl(serviceManager, blockTracker);
        getServer().getServicesManager().register(
                BuildersDreamApi.class, api, this, ServicePriority.Normal);

        // ────────────────────────────────────────────────
        // Done!
        // ────────────────────────────────────────────────
        long elapsed = System.currentTimeMillis() - start;
        getLogger().info("BuildersDream v" + getPluginMeta().getVersion() + " enabled in " + elapsed + "ms.");
    }

    @Override
    public void onDisable() {
        // Stop tasks
        if (serviceManager != null) {
            serviceManager.stopTickTask();
            serviceManager.saveAllServices();
        }
        if (combatFlyListener != null) {
            combatFlyListener.stopCombatCheckTask();
        }

        // Close database
        if (databaseManager != null) {
            databaseManager.close();
        }

        // Unregister preferences from PlayerSettings hub
        if (playerSettingsHook != null) {
            playerSettingsHook.unregisterSettings();
        }

        // Unregister API
        getServer().getServicesManager().unregisterAll(this);

        getLogger().info("BuildersDream disabled.");
    }

    // ──────────────────────────────────────────────────────────────
    // Accessors (for cross-class access if needed)
    // ──────────────────────────────────────────────────────────────

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public LangManager getLangManager() {
        return langManager;
    }

    public ServiceManager getServiceManager() {
        return serviceManager;
    }

    public BlockTracker getBlockTracker() {
        return blockTracker;
    }

    private void registerPermissions() {
        PluginManager pm = getServer().getPluginManager();
        registerPermission(pm, "buildersdream.use", PermissionDefault.TRUE,
                "Allows purchasing and using BuildersDream services");
        registerPermission(pm, "buildersdream.admin", PermissionDefault.OP,
                "Admin commands (reload, force-cancel, inspect)");
    }

    private void registerPermission(PluginManager pm, String node,
                                    PermissionDefault def, String description) {
        if (pm.getPermission(node) != null) return; // already registered — leave it
        pm.addPermission(new Permission(node, description, def));
    }
}

