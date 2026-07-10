package pt.henrique.buildersdream.economy;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

/**
 * Vault economy provider — wraps the Vault Economy API.
 * <p>
 * Vault itself is synchronous, but we wrap results in CompletableFuture
 * to keep the same API contract as MultiBankProvider. The actual Vault
 * calls must happen on the main thread (they are typically instant).
 */
public class VaultProvider {

    private boolean available = false;
    private Economy economy;

    /**
     * Initializes the Vault hook by looking up the Economy service.
     *
     * @param logger the logger for diagnostic output
     */
    public void init(Logger logger) {
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) {
            logger.info("[Economy] Vault not found.");
            return;
        }

        try {
            RegisteredServiceProvider<Economy> rsp =
                    Bukkit.getServicesManager().getRegistration(Economy.class);
            if (rsp != null) {
                economy = rsp.getProvider();
                available = true;
                logger.info("[Economy] Vault economy hooked successfully (" + economy.getName() + ").");
            } else {
                logger.warning("[Economy] Vault found but no economy provider registered.");
            }
        } catch (Exception e) {
            logger.warning("[Economy] Failed to hook Vault: " + e.getMessage());
        }
    }

    /**
     * @return true if Vault's Economy API is available
     */
    public boolean isAvailable() {
        return available;
    }

    /**
     * Gets the player's balance.
     * Vault is synchronous, so this completes immediately.
     *
     * @param uuid the player's UUID
     * @return a future with the balance
     */
    public CompletableFuture<Double> getBalance(UUID uuid) {
        if (!available) return CompletableFuture.completedFuture(0.0);
        try {
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            return CompletableFuture.completedFuture(economy.getBalance(player));
        } catch (Exception e) {
            return CompletableFuture.completedFuture(0.0);
        }
    }

    /**
     * Withdraws money from the player's account.
     *
     * @param uuid   the player's UUID
     * @param amount the amount to withdraw
     * @return a future with true if successful
     */
    public CompletableFuture<Boolean> withdraw(UUID uuid, double amount) {
        if (!available) return CompletableFuture.completedFuture(false);
        try {
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            return CompletableFuture.completedFuture(economy.withdrawPlayer(player, amount).transactionSuccess());
        } catch (Exception e) {
            return CompletableFuture.completedFuture(false);
        }
    }

    /**
     * Deposits money into the player's account.
     *
     * @param uuid   the player's UUID
     * @param amount the amount to deposit
     * @return a future with true if successful
     */
    public CompletableFuture<Boolean> deposit(UUID uuid, double amount) {
        if (!available) return CompletableFuture.completedFuture(false);
        try {
            OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
            return CompletableFuture.completedFuture(economy.depositPlayer(player, amount).transactionSuccess());
        } catch (Exception e) {
            return CompletableFuture.completedFuture(false);
        }
    }
}

