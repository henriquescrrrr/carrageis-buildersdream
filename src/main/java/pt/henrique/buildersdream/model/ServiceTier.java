package pt.henrique.buildersdream.model;

/**
 * Represents the two service tiers available in BuildersDream.
 * Each tier defines what features are included.
 */
public enum ServiceTier {

    /**
     * Full creative service — fly, haste, and building blocks via the GUI.
     */
    CREATIVE("creative", true, true, true),

    /**
     * Fly-only service — only flight, no haste or blocks.
     */
    FLY_ONLY("fly-only", true, false, false);

    private final String configKey;
    private final boolean includesFly;
    private final boolean includesHaste;
    private final boolean includesBlocks;

    ServiceTier(String configKey, boolean includesFly, boolean includesHaste, boolean includesBlocks) {
        this.configKey = configKey;
        this.includesFly = includesFly;
        this.includesHaste = includesHaste;
        this.includesBlocks = includesBlocks;
    }

    /**
     * @return the config.yml section key for this tier (e.g. "creative", "fly-only")
     */
    public String getConfigKey() {
        return configKey;
    }

    /**
     * @return true if this tier grants flight
     */
    public boolean includesFly() {
        return includesFly;
    }

    /**
     * @return true if this tier grants the haste effect
     */
    public boolean includesHaste() {
        return includesHaste;
    }

    /**
     * @return true if this tier grants access to the block picker GUI
     */
    public boolean includesBlocks() {
        return includesBlocks;
    }

    /**
     * Resolves a tier from its config key string.
     *
     * @param key the config key (e.g. "creative", "fly-only")
     * @return the matching ServiceTier, or null if not found
     */
    public static ServiceTier fromConfigKey(String key) {
        for (ServiceTier tier : values()) {
            if (tier.configKey.equalsIgnoreCase(key)) {
                return tier;
            }
        }
        return null;
    }
}

