package pt.henrique.buildersdream.economy;

import org.bukkit.Bukkit;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

/**
 * MultiBank economy provider — uses reflection to interact with the MultiBank API.
 * <p>
 * All operations return CompletableFuture — 100% async, NEVER .join() or .get().
 * <p>
 * MultiBank API flow:
 * <ol>
 *   <li>Get API via ServicesManager: {@code getRegistration(MultiBankApi.class).getProvider()}</li>
 *   <li>Get account: {@code api.getPrimaryAccount(UUID)} → {@code CompletableFuture<Account>}</li>
 *   <li>Get account ID: {@code account.getAccountId()} → {@code String}</li>
 *   <li>Get balance: {@code api.getBalanceCents(accountId)} → {@code CompletableFuture<Long>} (CENTS)</li>
 *   <li>Withdraw: {@code api.withdraw(accountId, cents, reason, actor)} → {@code CompletableFuture<TransactionResult>}</li>
 *   <li>Deposit: {@code api.deposit(accountId, cents, reason, actor)} → {@code CompletableFuture<TransactionResult>}</li>
 *   <li>Check result: {@code transactionResult.isSuccess()} → {@code boolean}</li>
 * </ol>
 * <p>
 * <b>CRITICAL</b>: MultiBank works in <b>cents</b> (long), not dollars (double).
 * 50000.0 dollars = 5000000L cents. All conversions multiply by 100.
 */
public class MultiBankProvider {

    private boolean available = false;

    // API instance (MultiBankApi from ServicesManager)
    private Object apiInstance;

    // Method references
    private Method getPrimaryAccountMethod;  // getPrimaryAccount(UUID) → CompletableFuture<Account>
    private Method getAccountIdMethod;       // Account.getAccountId() → String
    private Method getBalanceCentsMethod;    // getBalanceCents(String accountId) → CompletableFuture<Long>
    private Method withdrawMethod;           // withdraw(String accountId, long cents, String reason, UUID actor) → CompletableFuture<TransactionResult>
    private Method depositMethod;            // deposit(String accountId, long cents, String reason, UUID actor) → CompletableFuture<TransactionResult>
    private Method isSuccessMethod;          // TransactionResult.isSuccess() → boolean

    /**
     * Initializes the MultiBank hook via reflection and Bukkit ServicesManager.
     *
     * @param logger the logger for diagnostic output
     */
    public void init(Logger logger) {
        try {
            // 1. Find the API class
            Class<?> apiClass = Class.forName("pt.henrique.multibank.api.MultiBankApi");

            // 2. Get via ServicesManager (NOT getInstance — it doesn't exist!)
            var reg = Bukkit.getServicesManager().getRegistration(apiClass);
            if (reg == null || reg.getProvider() == null) {
                available = false;
                logger.info("[Economy] MultiBank plugin found but API not registered in ServicesManager.");
                return;
            }
            apiInstance = reg.getProvider();

            // 3. Get method references on the API instance
            getPrimaryAccountMethod = apiInstance.getClass().getMethod("getPrimaryAccount", UUID.class);

            // Account class methods — get the Account class via reflection
            Class<?> accountClass = Class.forName("pt.henrique.multibank.model.Account");
            getAccountIdMethod = accountClass.getMethod("getAccountId");

            // Balance method: getBalanceCents(String accountId) → CompletableFuture<Long>
            getBalanceCentsMethod = apiInstance.getClass().getMethod("getBalanceCents", String.class);

            // Withdraw: withdraw(String accountId, long cents, String reason, UUID actor) → CompletableFuture<TransactionResult>
            withdrawMethod = apiInstance.getClass().getMethod("withdraw",
                    String.class, long.class, String.class, UUID.class);

            // Deposit: deposit(String accountId, long cents, String reason, UUID actor) → CompletableFuture<TransactionResult>
            depositMethod = apiInstance.getClass().getMethod("deposit",
                    String.class, long.class, String.class, UUID.class);

            // TransactionResult.isSuccess() → boolean
            Class<?> resultClass = Class.forName("pt.henrique.multibank.economy.TransactionResult");
            isSuccessMethod = resultClass.getMethod("isSuccess");

            available = true;
            logger.info("[Economy] MultiBank API hooked successfully via ServicesManager.");

        } catch (ClassNotFoundException e) {
            available = false;
            logger.info("[Economy] MultiBank not found.");
        } catch (Exception e) {
            available = false;
            logger.warning("[Economy] MultiBank hook failed: " + e.getMessage());
        }
    }

    /**
     * @return true if the MultiBank API is available
     */
    public boolean isAvailable() {
        return available;
    }

    /**
     * Gets the player's balance in DOLLARS (double).
     * Internally fetches the primary account, then queries balance in cents,
     * and converts to dollars (cents / 100.0).
     *
     * @param uuid the player's UUID
     * @return a future with the balance in dollars, or 0.0 on failure
     */
    public CompletableFuture<Double> getBalance(UUID uuid) {
        if (!available) return CompletableFuture.completedFuture(0.0);

        return getAccountId(uuid).thenCompose(accountId -> {
            if (accountId == null) return CompletableFuture.completedFuture(0.0);
            try {
                @SuppressWarnings("unchecked")
                CompletableFuture<Long> future =
                        (CompletableFuture<Long>) getBalanceCentsMethod.invoke(apiInstance, accountId);
                return future.thenApply(cents -> cents / 100.0);
            } catch (Exception e) {
                return CompletableFuture.completedFuture(0.0);
            }
        }).exceptionally(ex -> 0.0);
    }

    /**
     * Withdraws an amount in DOLLARS from the player's primary account.
     * Converts to cents internally (amount × 100).
     *
     * @param uuid   the player's UUID
     * @param amount the amount in dollars to withdraw
     * @return a future with true if the withdrawal succeeded
     */
    public CompletableFuture<Boolean> withdraw(UUID uuid, double amount) {
        if (!available) return CompletableFuture.completedFuture(false);

        long cents = Math.round(amount * 100);

        return getAccountId(uuid).thenCompose(accountId -> {
            if (accountId == null) return CompletableFuture.completedFuture(false);
            try {
                @SuppressWarnings("unchecked")
                CompletableFuture<?> future = (CompletableFuture<?>)
                        withdrawMethod.invoke(apiInstance, accountId, cents,
                                "BuildersDream service purchase", uuid);
                return future.thenApply(result -> {
                    try {
                        return (boolean) isSuccessMethod.invoke(result);
                    } catch (Exception e) {
                        return false;
                    }
                });
            } catch (Exception e) {
                return CompletableFuture.completedFuture(false);
            }
        }).exceptionally(ex -> false);
    }

    /**
     * Deposits an amount in DOLLARS into the player's primary account.
     * Converts to cents internally (amount × 100).
     *
     * @param uuid   the player's UUID
     * @param amount the amount in dollars to deposit
     * @return a future with true if the deposit succeeded
     */
    public CompletableFuture<Boolean> deposit(UUID uuid, double amount) {
        if (!available) return CompletableFuture.completedFuture(false);

        long cents = Math.round(amount * 100);

        return getAccountId(uuid).thenCompose(accountId -> {
            if (accountId == null) return CompletableFuture.completedFuture(false);
            try {
                @SuppressWarnings("unchecked")
                CompletableFuture<?> future = (CompletableFuture<?>)
                        depositMethod.invoke(apiInstance, accountId, cents,
                                "BuildersDream refund", uuid);
                return future.thenApply(result -> {
                    try {
                        return (boolean) isSuccessMethod.invoke(result);
                    } catch (Exception e) {
                        return false;
                    }
                });
            } catch (Exception e) {
                return CompletableFuture.completedFuture(false);
            }
        }).exceptionally(ex -> false);
    }

    /**
     * Internal helper: resolves a player's primary account ID.
     * <p>
     * Flow: {@code getPrimaryAccount(UUID)} → {@code Account} → {@code getAccountId()} → {@code String}
     *
     * @param playerUuid the player's UUID
     * @return a future with the account ID string, or null if not found
     */
    private CompletableFuture<String> getAccountId(UUID playerUuid) {
        try {
            @SuppressWarnings("unchecked")
            CompletableFuture<Object> future =
                    (CompletableFuture<Object>) getPrimaryAccountMethod.invoke(apiInstance, playerUuid);
            return future.thenApply(account -> {
                if (account == null) return null;
                try {
                    return (String) getAccountIdMethod.invoke(account);
                } catch (Exception e) {
                    return null;
                }
            }).exceptionally(ex -> null);
        } catch (Exception e) {
            return CompletableFuture.completedFuture(null);
        }
    }
}
