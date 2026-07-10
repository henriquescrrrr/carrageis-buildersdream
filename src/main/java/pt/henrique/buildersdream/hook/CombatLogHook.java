package pt.henrique.buildersdream.hook;

import org.bukkit.Bukkit;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Reflection-based hook into the CombatLOG API.
 * <p>
 * Allows BuildersDream to detect when a player is in combat,
 * so fly can be disabled accordingly. If CombatLOG is not installed,
 * combat-based fly management is simply skipped.
 * <p>
 * CombatLOG exposes {@code pt.henrique.combatlog.api.CombatLogApi} as a Bukkit
 * service (registered in the {@link org.bukkit.plugin.ServicesManager}), exactly
 * like PlayerSettings — it has <b>no</b> {@code getInstance()} factory. The
 * relevant API methods are {@code isInCombat(UUID)} and {@code getLastOpponent(UUID)}.
 */
public class CombatLogHook {

    private boolean available = false;
    private Object apiInstance;
    private Method isInCombatMethod;
    private Method getLastOpponentMethod;

    /**
     * Initializes the hook by attempting to load the CombatLOG API via reflection.
     *
     * @param logger the logger for diagnostic output
     */
    public void init(Logger logger) {
        try {
            // Load the API class
            Class<?> apiClass = Class.forName("pt.henrique.combatlog.api.CombatLogApi");

            // Get the API instance via Bukkit ServicesManager (NOT getInstance — it doesn't exist)
            var reg = Bukkit.getServicesManager().getRegistration(apiClass);
            if (reg == null || reg.getProvider() == null) {
                available = false;
                logger.info("[Hook] CombatLOG API not registered in ServicesManager — combat fly management disabled.");
                return;
            }
            apiInstance = reg.getProvider();

            // Cache the isInCombat(UUID) and getLastOpponent(UUID) methods
            isInCombatMethod = apiClass.getMethod("isInCombat", UUID.class);
            getLastOpponentMethod = apiClass.getMethod("getLastOpponent", UUID.class);

            available = true;
            logger.info("[Hook] CombatLOG API hooked successfully via ServicesManager.");
        } catch (ClassNotFoundException e) {
            logger.info("[Hook] CombatLOG not found — combat fly management disabled.");
        } catch (Exception e) {
            logger.log(Level.WARNING, "[Hook] Failed to hook CombatLOG API.", e);
        }
    }

    /**
     * @return true if the CombatLOG API is available and hooked
     */
    public boolean isAvailable() {
        return available;
    }

    /**
     * Checks if a player is currently in combat.
     *
     * @param uuid the player's UUID
     * @return true if the player is combat-tagged, false otherwise or if unavailable
     */
    public boolean isInCombat(UUID uuid) {
        if (!available || apiInstance == null || isInCombatMethod == null) {
            return false;
        }
        try {
            Object result = isInCombatMethod.invoke(apiInstance, uuid);
            return result instanceof Boolean b && b;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Gets the UUID of the player's last combat opponent.
     *
     * @param uuid the player's UUID
     * @return the opponent's UUID, or null if not in combat / unknown / unavailable
     */
    public UUID getLastOpponent(UUID uuid) {
        if (!available || apiInstance == null || getLastOpponentMethod == null) {
            return null;
        }
        try {
            Object result = getLastOpponentMethod.invoke(apiInstance, uuid);
            return result instanceof UUID u ? u : null;
        } catch (Exception e) {
            return null;
        }
    }
}

