package pt.henrique.buildersdream.economy;

import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.ConfigManager;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

/**
 * Dual-provider economy manager — tries MultiBank first, falls back to Vault.
 * <p>
 * Priority is configurable in config.yml via the economy.priority list.
 * All operations are 100% async — NEVER .join() or .get().
 * <p>
 * Usage pattern:
 * <pre>
 *     economyManager.getBalance(uuid).thenAccept(balance -> {
 *         // runs async — schedule back to main thread if needed
 *     });
 * </pre>
 */
public class EconomyManager {

    private final MultiBankProvider multiBank;
    private final VaultProvider vault;
    private final List<String> priority;
    private final Logger logger;

    /**
     * Constructs the EconomyManager and initializes both providers.
     *
     * @param plugin the main plugin instance
     * @param config the configuration manager
     */
    public EconomyManager(BuildersDream plugin, ConfigManager config) {
        this.logger = plugin.getLogger();
        this.priority = config.getEconomyPriority();

        // Initialize providers
        this.multiBank = new MultiBankProvider();
        this.multiBank.init(logger);

        this.vault = new VaultProvider();
        this.vault.init(logger);

        // Log which provider is active
        if (getActiveProvider() != null) {
            logger.info("[Economy] Active provider: " + getActiveProviderName());
        } else {
            logger.severe("[Economy] No economy provider available! Service purchases will fail.");
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Public async operations
    // ──────────────────────────────────────────────────────────────

    /**
     * Gets a player's balance from the highest-priority available provider.
     *
     * @param uuid the player's UUID
     * @return a CompletableFuture with the balance (0.0 if no provider available)
     */
    public CompletableFuture<Double> getBalance(UUID uuid) {
        String provider = getActiveProvider();
        if ("MultiBank".equals(provider)) return multiBank.getBalance(uuid);
        if ("Vault".equals(provider)) return vault.getBalance(uuid);
        return CompletableFuture.completedFuture(0.0);
    }

    /**
     * Withdraws money from the player's account via the active provider.
     *
     * @param uuid   the player's UUID
     * @param amount the amount to withdraw
     * @return a CompletableFuture with true if the withdrawal succeeded
     */
    public CompletableFuture<Boolean> withdraw(UUID uuid, double amount) {
        String provider = getActiveProvider();
        if ("MultiBank".equals(provider)) return multiBank.withdraw(uuid, amount);
        if ("Vault".equals(provider)) return vault.withdraw(uuid, amount);
        return CompletableFuture.completedFuture(false);
    }

    /**
     * Deposits money into the player's account via the active provider.
     *
     * @param uuid   the player's UUID
     * @param amount the amount to deposit
     * @return a CompletableFuture with true if the deposit succeeded
     */
    public CompletableFuture<Boolean> deposit(UUID uuid, double amount) {
        String provider = getActiveProvider();
        if ("MultiBank".equals(provider)) return multiBank.deposit(uuid, amount);
        if ("Vault".equals(provider)) return vault.deposit(uuid, amount);
        return CompletableFuture.completedFuture(false);
    }

    // ──────────────────────────────────────────────────────────────
    // Provider resolution
    // ──────────────────────────────────────────────────────────────

    /**
     * Determines the active economy provider based on config priority and availability.
     *
     * @return "MultiBank", "Vault", or null if none available
     */
    private String getActiveProvider() {
        for (String name : priority) {
            if ("MultiBank".equalsIgnoreCase(name) && multiBank.isAvailable()) return "MultiBank";
            if ("Vault".equalsIgnoreCase(name) && vault.isAvailable()) return "Vault";
        }
        return null;
    }

    /**
     * @return the name of the active provider, or "None" if unavailable
     */
    public String getActiveProviderName() {
        String provider = getActiveProvider();
        return provider != null ? provider : "None";
    }

    /**
     * @return true if at least one economy provider is available
     */
    public boolean isAvailable() {
        return getActiveProvider() != null;
    }
}

