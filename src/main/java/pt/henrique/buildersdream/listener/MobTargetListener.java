package pt.henrique.buildersdream.listener;

import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;

/**
 * Creative-style mob apathy: while a service is ACTIVE (any tier), hostile mobs no
 * longer acquire the builder as a target — the same peace vanilla creative players get.
 * <p>
 * "Hostile" is the Bukkit {@link Enemy} marker interface, which in 1.21.11 covers the
 * whole family: every {@code Monster} (zombies, skeletons, creepers, Warden, Wither,
 * Zoglin, Breeze, ...), {@code Slime}/{@code MagmaCube} (all sizes — tiny slimes leave
 * creative players alone too), {@code Phantom}, {@code Ghast}, {@code Hoglin},
 * {@code Shulker} and {@code EnderDragon}.
 * <p>
 * Deliberately untouched: mob-vs-mob targeting, and non-{@code Enemy} neutral mobs —
 * an angry wolf defending its owner, bees, or an iron golem still behave vanilla.
 * Gated behind {@code combat.hostile-mobs-ignore-builders}.
 */
public class MobTargetListener implements Listener {

    /** Radius swept for already-aggroed mobs when a service activates or resumes. */
    private static final double CLEAR_TARGET_RADIUS = 32.0;

    private final ServiceManager serviceManager;
    private final ConfigManager config;

    public MobTargetListener(ServiceManager serviceManager, ConfigManager config) {
        this.serviceManager = serviceManager;
        this.config = config;
    }

    /**
     * Vetoes a hostile mob acquiring an ACTIVE-service player as target. Cancelling
     * leaves the mob's previous target untouched, so mob-vs-mob fights continue.
     * HIGH to decide the outcome; ignoreCancelled to respect an earlier veto.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (!config.isHostileMobsIgnoreBuilders()) return;
        if (!(event.getTarget() instanceof Player player)) return; // also skips null (forget-target)
        if (!(event.getEntity() instanceof Enemy)) return;
        if (!hasActiveService(player)) return;

        event.setCancelled(true);
    }

    /**
     * Clears existing aggro around a player: any hostile mob within
     * {@value #CLEAR_TARGET_RADIUS} blocks whose current target is this player is told
     * to stand down. Cancelling new acquisitions isn't enough — a mob already chasing
     * when the service activates/resumes keeps its target without ever re-firing the
     * target event. Wired into {@code ServiceManager.applyEffects} (purchase, resume,
     * join) via {@code setHostileTargetClearer}.
     * <p>
     * The resulting {@code setTarget(null)} fires a forget-target event (null target),
     * which {@link #onTarget} ignores — no self-cancellation.
     *
     * @param player the player whose attackers should stand down
     */
    public void clearHostileTargets(Player player) {
        if (!config.isHostileMobsIgnoreBuilders()) return;

        for (Entity entity : player.getNearbyEntities(
                CLEAR_TARGET_RADIUS, CLEAR_TARGET_RADIUS, CLEAR_TARGET_RADIUS)) {
            if (entity instanceof Mob mob && entity instanceof Enemy
                    && player.equals(mob.getTarget())) {
                mob.setTarget(null);
            }
        }
    }

    /**
     * @return true if the player has an ACTIVE service of any tier.
     */
    private boolean hasActiveService(Player player) {
        PlayerService service = serviceManager.getService(player.getUniqueId());
        return service != null && service.getState() == ServiceState.ACTIVE;
    }
}
