package pt.henrique.buildersdream.config;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.hook.PlayerSettingsHook;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Multi-locale language manager.
 * <p>
 * Loads language files from the plugin's lang/ directory. The player's preferred language
 * is determined via PlayerSettings API (reflection hook); if unavailable, falls back to
 * the global language set in config.yml.
 * <p>
 * All messages are parsed via Adventure's MiniMessage for rich formatting.
 */
public class LangManager {

    private static final MiniMessage MINI = MiniMessage.miniMessage();

    private final BuildersDream plugin;
    private final PlayerSettingsHook settingsHook;
    private final Logger logger;

    /** Map of locale code → (message key → raw MiniMessage string) */
    private final Map<String, Map<String, String>> locales = new HashMap<>();

    /** The fallback locale code from config.yml (e.g. "en_US") */
    private String defaultLocale;

    /**
     * Constructs the LangManager and loads all available language files.
     *
     * @param plugin       the main plugin instance
     * @param settingsHook the PlayerSettings hook for per-player locale detection
     */
    public LangManager(BuildersDream plugin, PlayerSettingsHook settingsHook) {
        this.plugin = plugin;
        this.settingsHook = settingsHook;
        this.logger = plugin.getLogger();
        reload();
    }

    /**
     * Reloads all language files from disk.
     * Saves defaults if they don't exist, then loads them into memory.
     */
    public void reload() {
        locales.clear();
        this.defaultLocale = plugin.getConfig().getString("language", "pt_PT");

        // Ensure lang directory exists
        File langDir = new File(plugin.getDataFolder(), "lang");
        if (!langDir.exists()) {
            langDir.mkdirs();
        }

        // Save default language files if they don't exist on disk
        String[] defaultLangs = {"en_US", "pt_PT", "fr_FR"};
        for (String lang : defaultLangs) {
            File langFile = new File(langDir, lang + ".yml");
            if (!langFile.exists()) {
                plugin.saveResource("lang/" + lang + ".yml", false);
            }
        }

        // Load all .yml files from the lang directory
        File[] files = langDir.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files != null) {
            for (File file : files) {
                String locale = file.getName().replace(".yml", "");
                Map<String, String> messages = loadLocaleFile(file, locale);
                locales.put(locale, messages);
                logger.info("Loaded language: " + locale + " (" + messages.size() + " keys)");
            }
        }

        // Ensure default locale is loaded
        if (!locales.containsKey(defaultLocale)) {
            logger.warning("Default language '" + defaultLocale + "' not found! Falling back to pt_PT.");
            defaultLocale = "pt_PT";
        }
    }

    /**
     * Loads a single locale file, merging with the embedded default to fill missing keys.
     *
     * @param file   the file on disk
     * @param locale the locale code
     * @return a map of message key → raw MiniMessage string
     */
    private Map<String, String> loadLocaleFile(File file, String locale) {
        Map<String, String> messages = new HashMap<>();

        // Load the embedded default for this locale (if it exists) as a base
        InputStream embedded = plugin.getResource("lang/" + locale + ".yml");
        if (embedded != null) {
            YamlConfiguration defaults = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(embedded, StandardCharsets.UTF_8));
            for (String key : defaults.getKeys(false)) {
                messages.put(key, defaults.getString(key, ""));
            }
        }

        // Override with user-edited values from disk
        YamlConfiguration userConfig = YamlConfiguration.loadConfiguration(file);
        for (String key : userConfig.getKeys(false)) {
            messages.put(key, userConfig.getString(key, ""));
        }

        return messages;
    }

    // ──────────────────────────────────────────────────────────────
    // Message retrieval
    // ──────────────────────────────────────────────────────────────

    /**
     * Gets the raw MiniMessage string for a key, resolved for the given player's locale.
     * Falls back to the default locale if the key is missing in the player's locale.
     *
     * @param player the player (for locale detection), or null for default locale
     * @param key    the message key
     * @return the raw MiniMessage string, or the key itself if not found
     */
    public String getRaw(Player player, String key) {
        String locale = getPlayerLocale(player);
        Map<String, String> messages = locales.getOrDefault(locale, locales.get(defaultLocale));

        String raw = messages != null ? messages.get(key) : null;

        // Fallback to default locale
        if (raw == null && !locale.equals(defaultLocale)) {
            Map<String, String> defaults = locales.get(defaultLocale);
            raw = defaults != null ? defaults.get(key) : null;
        }

        return raw != null ? raw : key;
    }

    /**
     * Gets a raw string with placeholder replacement.
     *
     * @param player       the player for locale detection
     * @param key          the message key
     * @param replacements alternating key-value pairs, e.g. "{price}", "50000"
     * @return the processed raw string
     */
    public String getRaw(Player player, String key, String... replacements) {
        String raw = getRaw(player, key);
        // Replace {prefix} with the actual prefix
        if (raw.contains("{prefix}")) {
            raw = raw.replace("{prefix}", getRaw(player, "prefix"));
        }
        // Replace custom placeholders
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            raw = raw.replace(replacements[i], replacements[i + 1]);
        }
        return raw;
    }

    /**
     * Parses a message key into a Component with placeholder replacement.
     *
     * @param player       the player for locale detection
     * @param key          the message key
     * @param replacements alternating key-value pairs
     * @return the parsed Adventure Component
     */
    public Component get(Player player, String key, String... replacements) {
        return MINI.deserialize(getRaw(player, key, replacements));
    }

    /**
     * Sends a message to a player, resolved for their locale.
     *
     * @param player       the target player
     * @param key          the message key
     * @param replacements alternating key-value pairs
     */
    public void send(Player player, String key, String... replacements) {
        player.sendMessage(get(player, key, replacements));
    }

    /**
     * Sends a message to a player's action bar, resolved for their locale.
     *
     * @param player       the target player
     * @param key          the message key
     * @param replacements alternating key-value pairs
     */
    public void sendActionBar(Player player, String key, String... replacements) {
        player.sendActionBar(get(player, key, replacements));
    }

    // ──────────────────────────────────────────────────────────────
    // Locale detection
    // ──────────────────────────────────────────────────────────────

    /**
     * Determines the locale for a player.
     * Uses PlayerSettings API if available, otherwise falls back to config default.
     *
     * @param player the player, or null
     * @return the locale code (e.g. "en_US")
     */
    private String getPlayerLocale(Player player) {
        if (player != null && settingsHook.isAvailable()) {
            String locale = settingsHook.getLanguage(player.getUniqueId());
            if (locale != null && locales.containsKey(locale)) {
                return locale;
            }
        }
        return defaultLocale;
    }

    /**
     * @return the default locale code from config
     */
    public String getDefaultLocale() {
        return defaultLocale;
    }
}

