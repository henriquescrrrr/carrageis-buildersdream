package pt.henrique.buildersdream.listener;

import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.scheduler.BukkitTask;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.hook.CombatLogHook;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages fly state in relation to combat.
 * <p>
 * Rules handled:
 * <ol start="14">
 *   <li>Fly disabled in combat — the instant the player enters combat, fly is cut</li>
 *   <li>1 minute clean period — after combat ends, wait {@code clean-period-seconds} before fly re-enables</li>
 *   <li>Fly re-enables automatically after the clean period (if service still active)</li>
 * </ol>
 * <p>
 * <b>What counts as combat:</b> a hit involving a fly-service player and another player —
 * in <em>either</em> direction (the player as attacker or as victim) and including
 * projectiles such as arrows (the first hit already triggers it). Hits involving <b>mobs</b>
 * only count when {@code combat.mob-combat-disables-fly} is enabled (off by default: PvE
 * shouldn't cost a builder their flight). This detection is done by BuildersDream itself via
 * {@link EntityDamageByEntityEvent}. When CombatLOG is installed, its PvP tag is used
 * <em>in addition</em> to this, so the player is considered in combat if either source says so.
 * <p>
 * While fly is disabled by combat, fall damage is cancelled for the whole disabled window
 * (start → clean period end), so the forced descent from a high altitude never kills the player.
 */
public class CombatFlyListener implements Listener {

    private final BuildersDream plugin;
    private final ServiceManager serviceManager;
    private final CombatLogHook combatHook;
    private final ConfigManager config;
    private final LangManager lang;

    /** Players who currently have fly disabled due to combat — maps to when it was disabled. */
    private final Map<UUID, Long> combatFlyDisabledAt = new ConcurrentHashMap<>();

    /** BuildersDream-side combat tag: player UUID → epoch millis until which they count as in combat. */
    private final Map<UUID, Long> combatTagUntil = new ConcurrentHashMap<>();

    /** Active cooldown tasks for the clean period. */
    private final Map<UUID, BukkitTask> cleanPeriodTasks = new ConcurrentHashMap<>();

    /** Tracks the last known combat state to detect transitions. */
    private final Map<UUID, Boolean> lastCombatState = new ConcurrentHashMap<>();

    /** The tick task that polls combat state (drives combat-end transitions). */
    private BukkitTask combatCheckTask;

    public CombatFlyListener(BuildersDream plugin, ServiceManager serviceManager,
                             CombatLogHook combatHook, ConfigManager config, LangManager lang) {
        this.plugin = plugin;
        this.serviceManager = serviceManager;
        this.combatHook = combatHook;
        this.config = config;
        this.lang = lang;
    }

    /**
     * Starts the combat state polling task.
     * <p>
     * Runs regardless of whether CombatLOG is present: BuildersDream detects mob/PvP combat
     * itself, and the poll is what notices when that combat tag expires so fly can re-enable.
     */
    public void startCombatCheckTask() {
        // Poll every 10 ticks (0.5 seconds) for responsive combat-end detection.
        combatCheckTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::checkCombatStates, 10L, 10L);
    }

    /**
     * Stops the combat check task. Called on plugin disable.
     */
    public void stopCombatCheckTask() {
        if (combatCheckTask != null) {
            combatCheckTask.cancel();
            combatCheckTask = null;
        }
        // Cancel all pending clean period tasks
        cleanPeriodTasks.values().forEach(BukkitTask::cancel);
        cleanPeriodTasks.clear();
    }

    // ──────────────────────────────────────────────────────────────
    // Combat detection (mobs + players, both directions, projectiles)
    // ──────────────────────────────────────────────────────────────

    /**
     * Tags a fly-service player as in combat whenever they hit, or are hit by, a mob or
     * another player (arrows and other projectiles included). The first hit is enough.
     * <p>
     * PvE is opt-in: mob hits only tag when {@code combat.mob-combat-disables-fly} is
     * enabled (default off — punching a zombie mid-build shouldn't cost ~70s of flight).
     * PvP always tags, both directions, projectiles included; the CombatLOG PvP hook is
     * independent of this and stays authoritative either way.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCombatHit(EntityDamageByEntityEvent event) {
        Entity victimEntity = event.getEntity();
        Entity damagerSource = resolveDamagerEntity(event); // the living source: shooter for projectiles

        // Case A: a fly-service player is the victim of a mob/player hit.
        if (victimEntity instanceof Player victim
                && isFlyServiceActive(victim)
                && isCombatant(damagerSource)
                && !damagerSource.equals(victim)
                && shouldTag(damagerSource)) {
            enterCombat(victim);
        }

        // Case B: a fly-service player is the attacker, hitting a mob/player.
        if (damagerSource instanceof Player attacker
                && isFlyServiceActive(attacker)
                && isCombatant(victimEntity)
                && !victimEntity.equals(attacker)
                && shouldTag(victimEntity)) {
            enterCombat(attacker);
        }
    }

    /**
     * PvE gate for the combat tag: when the other party in the hit is a mob, tagging
     * requires {@code combat.mob-combat-disables-fly}. When it's a player (PvP), the
     * hit always tags.
     *
     * @param otherParty the entity on the other side of the hit (victim when the
     *                   service player attacks; resolved damager when they're hit)
     */
    private boolean shouldTag(Entity otherParty) {
        return otherParty instanceof Player || config.isMobCombatDisablesFly();
    }

    /**
     * Resolves the living source of the damage: the shooter for projectiles, otherwise the
     * direct damager. Returns the raw damager when no living shooter can be resolved.
     */
    private Entity resolveDamagerEntity(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Projectile projectile) {
            ProjectileSource shooter = projectile.getShooter();
            if (shooter instanceof Entity shooterEntity) {
                return shooterEntity;
            }
        }
        return damager;
    }

    /**
     * @return true if the entity is a real combat participant (a mob or player), excluding
     *         passive props like armor stands.
     */
    private boolean isCombatant(Entity entity) {
        return entity instanceof LivingEntity && !(entity instanceof ArmorStand);
    }

    /**
     * @return true if the player has an ACTIVE service whose tier includes fly.
     */
    private boolean isFlyServiceActive(Player player) {
        PlayerService service = serviceManager.getService(player.getUniqueId());
        return service != null
                && service.getState() == ServiceState.ACTIVE
                && service.getTier().includesFly();
    }

    /**
     * Refreshes the BuildersDream combat tag for the player and immediately re-evaluates
     * their combat state (so fly is cut on the very first hit, not on the next poll tick).
     */
    private void enterCombat(Player player) {
        long until = System.currentTimeMillis() + config.getCombatTagSeconds() * 1000L;
        combatTagUntil.put(player.getUniqueId(), until);
        evaluate(player);
    }

    // ──────────────────────────────────────────────────────────────
    // Combat state polling
    // ──────────────────────────────────────────────────────────────

    /**
     * Re-evaluates combat state for all players with active fly services. Picks up combat
     * end (BuildersDream tag expired) and any CombatLOG PvP transitions.
     */
    private void checkCombatStates() {
        for (Map.Entry<UUID, PlayerService> entry : serviceManager.getActiveServices().entrySet()) {
            UUID uuid = entry.getKey();
            PlayerService service = entry.getValue();

            // Only care about active services with fly
            if (service.getState() != ServiceState.ACTIVE || !service.getTier().includesFly()) continue;

            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) continue;

            evaluate(player);
        }
    }

    /**
     * Runs the combat state-transition logic for a single player.
     */
    private void evaluate(Player player) {
        UUID uuid = player.getUniqueId();
        boolean currentlyInCombat = isInCombat(uuid);
        Boolean previousState = lastCombatState.get(uuid);

        if (previousState == null) {
            // First check — initialize
            lastCombatState.put(uuid, currentlyInCombat);
            if (currentlyInCombat) {
                onCombatStart(player);
            }
            return;
        }

        if (!previousState && currentlyInCombat) {
            onCombatStart(player);
        } else if (previousState && !currentlyInCombat) {
            onCombatEnd(player);
        }

        lastCombatState.put(uuid, currentlyInCombat);
    }

    /**
     * Unified combat predicate: in combat if CombatLOG (PvP) says so, or our own tag
     * (mob/PvP) is still active.
     */
    private boolean isInCombat(UUID uuid) {
        if (combatHook.isInCombat(uuid)) return true;
        Long until = combatTagUntil.get(uuid);
        return until != null && System.currentTimeMillis() < until;
    }

    /**
     * Called when a player enters combat while having an active fly service.
     */
    private void onCombatStart(Player player) {
        UUID uuid = player.getUniqueId();

        // Cancel any pending clean period task
        BukkitTask existingTask = cleanPeriodTasks.remove(uuid);
        if (existingTask != null) existingTask.cancel();

        boolean wasDisabled = combatFlyDisabledAt.containsKey(uuid);

        // Disable fly
        player.setFlying(false);
        player.setAllowFlight(false);
        combatFlyDisabledAt.put(uuid, System.currentTimeMillis());

        // Only announce on the actual transition into combat (not on tag refreshes mid-combat)
        if (!wasDisabled) {
            lang.send(player, "service-fly-disabled-combat");
        }
    }

    /**
     * Called when a player exits combat. Starts the clean period timer.
     */
    private void onCombatEnd(Player player) {
        UUID uuid = player.getUniqueId();

        if (!combatFlyDisabledAt.containsKey(uuid)) return;

        int cleanSeconds = config.getCombatCleanPeriodSeconds();
        lang.send(player, "service-fly-cooldown",
                "{time}", String.valueOf(cleanSeconds));

        // Schedule fly re-enable after clean period
        BukkitTask task = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            cleanPeriodTasks.remove(uuid);
            combatFlyDisabledAt.remove(uuid);

            // Only re-enable if the player is online and still has an active service
            Player p = plugin.getServer().getPlayer(uuid);
            if (p == null || !p.isOnline()) return;

            PlayerService service = serviceManager.getService(uuid);
            if (service != null && service.getState() == ServiceState.ACTIVE && service.getTier().includesFly()) {
                p.setAllowFlight(true);
                p.setFlying(true);
                lang.send(p, "service-fly-restored");
            }
        }, cleanSeconds * 20L);

        cleanPeriodTasks.put(uuid, task);
    }

    // ──────────────────────────────────────────────────────────────
    // Rule 14: Cancel fall damage while fly is disabled by combat
    // ──────────────────────────────────────────────────────────────

    /**
     * Cancels fall damage for any player whose fly is currently disabled because of combat.
     * The flag is set the moment combat starts and cleared only when the clean period ends,
     * so a fall from any altitude — even a long one started the instant fly was cut — is fully
     * covered. Gated behind {@code combat.cancel-combat-fall-damage}.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player player)) return;
        if (!config.isCancelCombatFallDamage()) return;

        if (combatFlyDisabledAt.containsKey(player.getUniqueId())) {
            event.setCancelled(true);
        }
    }

    /**
     * @return true if the player's fly is currently locked by combat — either mid-combat
     *         or waiting out the clean period. {@code ServiceManager.applyEffects} consults
     *         this so a pause→resume (or a purchase mid-fight) can't restore flight early.
     */
    public boolean isFlyBlocked(UUID uuid) {
        return combatFlyDisabledAt.containsKey(uuid) || isInCombat(uuid);
    }

    /**
     * Drops all combat tracking for a player when they disconnect, so stale state can't
     * linger (e.g. keep cancelling fall damage) across a relog.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        cleanup(event.getPlayer().getUniqueId());
    }

    /**
     * Cleans up tracking data for a player (called on quit/service end).
     */
    public void cleanup(UUID uuid) {
        combatFlyDisabledAt.remove(uuid);
        combatTagUntil.remove(uuid);
        lastCombatState.remove(uuid);
        BukkitTask task = cleanPeriodTasks.remove(uuid);
        if (task != null) task.cancel();
    }
}
