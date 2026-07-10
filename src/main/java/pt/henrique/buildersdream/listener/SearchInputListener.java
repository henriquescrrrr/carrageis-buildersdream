package pt.henrique.buildersdream.listener;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.gui.GuiListener;

/**
 * Captures the next chat line from a player who pressed the block-picker's search
 * button, turning it into a block search — the equivalent of typing in creative
 * mode's search bar.
 * <p>
 * The captured line is cancelled (never broadcast) and handed to
 * {@link GuiListener#handleSearchInput(Player, String)} on the main thread.
 */
public class SearchInputListener implements Listener {

    private final BuildersDream plugin;
    private final GuiListener guiListener;

    public SearchInputListener(BuildersDream plugin, GuiListener guiListener) {
        this.plugin = plugin;
        this.guiListener = guiListener;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (!guiListener.isAwaitingSearch(player.getUniqueId())) return;

        // This line is the search query — swallow it so it isn't sent to chat.
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());

        // Opening an inventory must happen on the main thread.
        plugin.getServer().getScheduler().runTask(plugin,
                () -> guiListener.handleSearchInput(player, text));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        guiListener.cancelAwaitingSearch(event.getPlayer().getUniqueId());
    }
}
