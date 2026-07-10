package pt.henrique.buildersdream.hook;

import org.bukkit.Bukkit;
import org.bukkit.Material;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Reflection-based hook into the PlayerSettings API.
 * <p>
 * Allows BuildersDream to detect a player's preferred language without
 * a compile-time dependency on the PlayerSettings plugin.
 * Also registers plugin-specific preferences (timer-display, expiry-warning, block-place-sound)
 * in the PlayerSettings preferences hub.
 * If the plugin is not present, all methods gracefully return null/false/defaults.
 */
public class PlayerSettingsHook {

    private boolean available = false;
    private Object apiInstance;
    private Method getLanguageMethod;

    // ─── Preferences API methods ───
    private Method registerCategoryMethod;
    private Method registerToggleMethod;
    private Method registerEnumMethod;
    private Method unregisterAllMethod;
    private Method getBooleanMethod;
    private Method getStringMethod;

    /**
     * Initializes the hook by attempting to load the PlayerSettings API via reflection.
     *
     * @param logger the logger for diagnostic output
     */
    public void init(Logger logger) {
        try {
            // Load the API class
            Class<?> apiClass = Class.forName("pt.henrique.playersettings.api.PlayerSettingsApi");

            // Get API instance via Bukkit ServicesManager (NOT getInstance — it doesn't exist)
            var reg = Bukkit.getServicesManager().getRegistration(apiClass);
            if (reg == null || reg.getProvider() == null) {
                available = false;
                logger.info("[Hook] PlayerSettings API not registered in ServicesManager.");
                return;
            }
            apiInstance = reg.getProvider();

            // Cache the getLanguage(UUID) method
            getLanguageMethod = apiInstance.getClass().getMethod("getLanguage", UUID.class);

            available = true;
            logger.info("[Hook] PlayerSettings API hooked successfully via ServicesManager.");

            // Try to get the preferences API methods (may not be available on older versions)
            try {
                registerCategoryMethod = apiClass.getMethod("registerCategory",
                        String.class, Material.class, int.class);
                registerToggleMethod = apiClass.getMethod("registerToggle",
                        String.class, String.class, boolean.class, Material.class, int.class);
                registerEnumMethod = apiClass.getMethod("registerEnum",
                        String.class, String.class, String.class, List.class, Material.class, int.class);
                unregisterAllMethod = apiClass.getMethod("unregisterAll", String.class);
                getBooleanMethod = apiClass.getMethod("getBoolean", UUID.class, String.class, boolean.class);
                getStringMethod = apiClass.getMethod("getString", UUID.class, String.class, String.class);
                logger.info("[Hook] PlayerSettings preferences API available.");
            } catch (NoSuchMethodException e) {
                // PlayerSettings doesn't have the new preferences API yet — skip registration
                logger.info("[Hook] PlayerSettings preferences API not available — using defaults.");
            }
        } catch (ClassNotFoundException e) {
            logger.info("[Hook] PlayerSettings not found — using default language for all players.");
        } catch (Exception e) {
            logger.log(Level.WARNING, "[Hook] Failed to hook PlayerSettings API.", e);
        }
    }

    /**
     * @return true if the PlayerSettings API is available and hooked
     */
    public boolean isAvailable() {
        return available;
    }

    /**
     * Gets the preferred language for a player via the PlayerSettings API.
     *
     * @param uuid the player's UUID
     * @return the locale code (e.g. "pt_PT"), or null if unavailable
     */
    public String getLanguage(UUID uuid) {
        if (!available || apiInstance == null || getLanguageMethod == null) {
            return null;
        }
        try {
            Object result = getLanguageMethod.invoke(apiInstance, uuid);
            return result != null ? result.toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Preferences Registration
    // ──────────────────────────────────────────────────────────────

    /**
     * Registers BuildersDream's preferences in the PlayerSettings hub.
     * <p>
     * Settings registered:
     * <ul>
     *   <li><b>timer-display</b> (enum: actionbar, bossbar, none) — how to display remaining time</li>
     *   <li><b>expiry-warning</b> (toggle, default: true) — warn when &lt; 10 minutes remain</li>
     *   <li><b>block-place-sound</b> (toggle, default: true) — play sound when placing dream blocks</li>
     * </ul>
     */
    public void registerSettings() {
        if (!available || registerCategoryMethod == null) return;
        try {
            registerCategoryMethod.invoke(apiInstance, "buildersdream", Material.GOLDEN_PICKAXE, 40);
            registerEnumMethod.invoke(apiInstance, "buildersdream", "timer-display", "actionbar",
                    List.of("actionbar", "bossbar", "none"), Material.CLOCK, 1);
            registerToggleMethod.invoke(apiInstance, "buildersdream", "expiry-warning", true, Material.BELL, 2);
            registerToggleMethod.invoke(apiInstance, "buildersdream", "block-place-sound", true, Material.NOTE_BLOCK, 3);
            registerToggleMethod.invoke(apiInstance, "buildersdream", "block-menu-item", true, Material.NETHER_STAR, 4);
            registerToggleMethod.invoke(apiInstance, "buildersdream", "chat-shortcut", true, Material.OAK_SIGN, 5);
        } catch (Exception ignored) {
            // Silently skip if registration fails
        }
    }

    /**
     * Unregisters all BuildersDream preferences from the PlayerSettings hub.
     */
    public void unregisterSettings() {
        if (!available || unregisterAllMethod == null) return;
        try {
            unregisterAllMethod.invoke(apiInstance, "buildersdream");
        } catch (Exception ignored) {
            // Silently skip
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Preferences Readers
    // ──────────────────────────────────────────────────────────────

    /**
     * Gets a boolean setting value for a player using the full key (e.g. "buildersdream.expiry-warning").
     *
     * @param uuid         the player's UUID
     * @param fullKey      the full setting key (e.g. "buildersdream.expiry-warning")
     * @param defaultValue the default value if the setting is not set or API unavailable
     * @return the setting value
     */
    public boolean getSetting(UUID uuid, String fullKey, boolean defaultValue) {
        if (!available || getBooleanMethod == null) return defaultValue;
        try {
            return (boolean) getBooleanMethod.invoke(apiInstance, uuid, fullKey, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    /**
     * Gets a string/enum setting value for a player using the full key (e.g. "buildersdream.timer-display").
     *
     * @param uuid         the player's UUID
     * @param fullKey      the full setting key (e.g. "buildersdream.timer-display")
     * @param defaultValue the default value if the setting is not set or API unavailable
     * @return the setting value
     */
    public String getStringSetting(UUID uuid, String fullKey, String defaultValue) {
        if (!available || getStringMethod == null) return defaultValue;
        try {
            return (String) getStringMethod.invoke(apiInstance, uuid, fullKey, defaultValue);
        } catch (Exception e) {
            return defaultValue;
        }
    }
}

