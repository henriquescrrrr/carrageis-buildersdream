package pt.henrique.buildersdream.listener;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.gui.GuiListener;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;

/**
 * Opens the block-picker GUI when a player uses the BuildersDream menu item — a
 * hotbar shortcut given on purchase / join (the "button" to reach the block
 * selector without typing a command).
 * <p>
 * The item is dream-tagged, so {@link ItemProtectionListener} already prevents
 * dropping / moving / crafting it and {@link ServiceManager#cleanupItems} removes
 * it on service expiry, cancel, or death.
 */
public class MenuItemListener implements Listener {

    private final ServiceManager serviceManager;
    private final GuiListener guiListener;
    private final LangManager lang;

    public MenuItemListener(ServiceManager serviceManager, GuiListener guiListener, LangManager lang) {
        this.serviceManager = serviceManager;
        this.guiListener = guiListener;
        this.lang = lang;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent event) {
        // Main hand only — avoids the event firing twice (main + off hand).
        if (event.getHand() != EquipmentSlot.HAND) return;

        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack item = event.getItem();
        if (!serviceManager.isMenuItem(item)) return;

        // It's our menu item — never let the vanilla interaction (place / use) run.
        event.setCancelled(true);

        Player player = event.getPlayer();
        PlayerService service = serviceManager.getService(player.getUniqueId());
        if (service == null || !service.getTier().includesBlocks()
                || service.getState() != ServiceState.ACTIVE) {
            lang.send(player, "service-not-active");
            return;
        }

        guiListener.getBlockPickerGui().open(player);
    }
}
