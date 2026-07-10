package pt.henrique.buildersdream.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;

/**
 * Handles service lifecycle events tied to player join/quit.
 * <p>
 * On join:
 * <ul>
 *   <li>If the player's service has expired → cleanup and delete</li>
 *   <li>If ACTIVE → auto-resume timer, apply effects</li>
 *   <li>If PAUSED → do nothing until they /builder resume</li>
 * </ul>
 * On quit:
 * <ul>
 *   <li>If ACTIVE → snapshot remaining time, remove effects (free auto-pause)</li>
 * </ul>
 */
public class ServiceLifecycleListener implements Listener {

    private final BuildersDream plugin;
    private final ServiceManager serviceManager;
    private final LangManager lang;

    public ServiceLifecycleListener(BuildersDream plugin, ServiceManager serviceManager, LangManager lang) {
        this.plugin = plugin;
        this.serviceManager = serviceManager;
        this.lang = lang;
    }

    // ──────────────────────────────────────────────────────────────
    // Player Join
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.NORMAL)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PlayerService service = serviceManager.getService(player.getUniqueId());

        if (service == null) {
            // No service, but dream-tagged items may have survived (e.g. the service
            // expired while they were offline, so cleanup never saw the inventory).
            // Cheap PDC scan — a no-op for clean players.
            serviceManager.cleanupItems(player);
            return;
        }

        // Check if expired
        if (service.isExpired()) {
            serviceManager.expireService(player.getUniqueId(), player);
            return;
        }

        if (service.getState() == ServiceState.ACTIVE) {
            // Auto-resume: set lastResumedAt to now
            service.setLastResumedAt(System.currentTimeMillis());
            // 2-tick delay: the server overrides fly state during PlayerJoinEvent tick,
            // so we must apply effects after the server finishes spawning the player.
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline()) {
                    serviceManager.applyEffects(player, service);
                    // Restore the block-menu hotbar item if missing (toggle-aware, Creative only)
                    serviceManager.giveMenuItem(player);
                    lang.send(player, "service-resumed",
                            "{remaining}", service.getRemainingFormatted());
                }
            }, 2L);
        }
        // If PAUSED: effects are not applied — player must /builder resume
    }

    // ──────────────────────────────────────────────────────────────
    // Player Quit
    // ──────────────────────────────────────────────────────────────

    @EventHandler(priority = EventPriority.NORMAL)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        PlayerService service = serviceManager.getService(player.getUniqueId());

        if (service == null) return;

        if (service.getState() == ServiceState.ACTIVE) {
            // Snapshot remaining time (free auto-pause — does NOT use a pause slot)
            service.snapshotRemaining();
            // Persist to DB so the remaining time is saved
            serviceManager.saveServiceToDb(service);
        }

        // Remove effects (player is leaving anyway, but be safe)
        serviceManager.removeEffects(player);
    }
}



