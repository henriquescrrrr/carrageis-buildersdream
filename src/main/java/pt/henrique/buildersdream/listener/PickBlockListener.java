package pt.henrique.buildersdream.listener;

import io.papermc.paper.event.player.PlayerPickBlockEvent;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.BlockCategory;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;

/**
 * Creative-parity middle-click pick-block for players with an ACTIVE blocks service.
 * <p>
 * Since 1.21.4 pick-block is fully server-side and Paper exposes it as
 * {@link PlayerPickBlockEvent}. The event fires in survival too; {@code sourceSlot == -1}
 * means the server found no matching item in the inventory — for a survival player
 * vanilla then does nothing, which is exactly the gap this listener fills: it cancels
 * the (no-op) default and hands out a dream copy of the picked block in the hotbar,
 * via {@link ServiceManager#pickDreamBlock}.
 * <p>
 * Deliberately untouched:
 * <ul>
 *   <li>Players without an ACTIVE blocks service (no service, PAUSED, or Fly-Only tier)
 *       — vanilla behaviour stays intact.</li>
 *   <li>Picks the vanilla search can satisfy ({@code sourceSlot != -1}) — vanilla's own
 *       slot swap already works.</li>
 *   <li>Real creative/spectator players — creative spawns the item itself.</li>
 * </ul>
 * Anti-dupe notes: the handed-out item is built exclusively by
 * {@code ServiceManager.buildDreamBlock} (PDC-tagged, never real), the material gate is
 * identical to the picker GUI's, and block-entity data is never copied — a ctrl+pick
 * ({@code isIncludeData()}) yields the same clean dream block as a plain pick. Picking
 * a tracked dream block or the equivalent real block gives the same result.
 */
public class PickBlockListener implements Listener {

    private final ServiceManager serviceManager;
    private final ConfigManager config;
    private final LangManager lang;

    public PickBlockListener(ServiceManager serviceManager, ConfigManager config, LangManager lang) {
        this.serviceManager = serviceManager;
        this.config = config;
        this.lang = lang;
    }

    /**
     * Fills the survival pick-block gap for service players. HIGH so the decision wins
     * over ordinary handlers; ignoreCancelled so another plugin's veto is respected.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickBlock(PlayerPickBlockEvent event) {
        if (!config.isPickBlockEnabled()) return;

        // The server found a real matching stack — vanilla's swap handles it.
        if (event.getSourceSlot() != -1) return;

        Player player = event.getPlayer();
        GameMode gm = player.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return;

        PlayerService service = serviceManager.getService(player.getUniqueId());
        if (service == null || service.getState() != ServiceState.ACTIVE
                || !service.getTier().includesBlocks()) {
            return; // no blocks service — leave the vanilla (survival no-op) behaviour alone
        }

        // Resolve the ITEM a player would place this block with (WALL_TORCH → TORCH,
        // crops → seeds, ...). Blocks with no item form resolve to AIR.
        Material mat = event.getBlock().getBlockData().getPlacementMaterial();
        if (mat.isAir() || !mat.isBlock() || !mat.isItem()) {
            return; // nothing placeable to hand out — stay silent, like vanilla
        }
        if (BlockCategory.isExcluded(mat)) {
            // Deliberately unavailable (ores, containers, TNT...). Action bar, not chat:
            // middle-click is spammable and this is only a gentle "not this one".
            lang.sendActionBar(player, "pick-block-unavailable");
            return;
        }

        // From here the pick is ours. Vanilla would no-op anyway (survival + item
        // absent), but cancel explicitly so nothing downstream acts on the event.
        event.setCancelled(true);

        if (!serviceManager.pickDreamBlock(player, mat, event.getTargetSlot())) {
            // Gates were re-checked inside (same-tick, main thread — they can't have
            // changed); the only failure left is "no room to relocate the held item".
            lang.sendActionBar(player, "pick-inventory-full");
        }
    }
}
