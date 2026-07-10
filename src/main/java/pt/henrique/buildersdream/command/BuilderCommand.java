package pt.henrique.buildersdream.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.gui.GuiListener;
import pt.henrique.buildersdream.manager.ServiceManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;

import java.util.Map;
import java.util.UUID;

/**
 * Registers the /builder command using Paper's Brigadier lifecycle API.
 * <p>
 * Subcommands:
 * <ul>
 *   <li>/builder — opens MainMenuGui</li>
 *   <li>/builder blocks — opens BlockPickerGui</li>
 *   <li>/builder pause — pauses the service</li>
 *   <li>/builder resume — resumes the service</li>
 *   <li>/builder cancel — cancels the service</li>
 *   <li>/builder status — shows remaining time in chat</li>
 *   <li>/builder reload — admin: reloads config + langs</li>
 *   <li>/builder forcecancel &lt;player&gt; — admin: force-cancels a player's service</li>
 *   <li>/builder inspect &lt;player&gt; — admin: shows a player's service info</li>
 * </ul>
 */
@SuppressWarnings("UnstableApiUsage")
public class BuilderCommand {

    private final BuildersDream plugin;
    private final ServiceManager serviceManager;
    private final ConfigManager config;
    private final LangManager lang;
    private final GuiListener guiListener;

    public BuilderCommand(BuildersDream plugin, ServiceManager serviceManager, ConfigManager config,
                          LangManager lang, GuiListener guiListener) {
        this.plugin = plugin;
        this.serviceManager = serviceManager;
        this.config = config;
        this.lang = lang;
        this.guiListener = guiListener;
    }

    /**
     * Registers the /builder command via Paper's Brigadier lifecycle events.
     */
    public void register() {
        LifecycleEventManager<Plugin> lifecycleManager = plugin.getLifecycleManager();

        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            final Commands commands = event.registrar();

            // Build the command tree
            var builder = Commands.literal("builder")
                    // /builder (no args) → open main menu
                    .executes(ctx -> {
                        if (!(ctx.getSource().getSender() instanceof Player player)) {
                            ctx.getSource().getSender().sendMessage(
                                    net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                                            .deserialize(lang.getRaw(null, "player-only")));
                            return Command.SINGLE_SUCCESS;
                        }
                        if (!player.hasPermission("buildersdream.use")) {
                            lang.send(player, "no-permission");
                            return Command.SINGLE_SUCCESS;
                        }
                        guiListener.getMainMenuGui().open(player);
                        return Command.SINGLE_SUCCESS;
                    })
                    // /builder blocks
                    .then(Commands.literal("blocks").executes(ctx -> {
                        if (!(ctx.getSource().getSender() instanceof Player player)) return Command.SINGLE_SUCCESS;
                        if (!player.hasPermission("buildersdream.use")) {
                            lang.send(player, "no-permission");
                            return Command.SINGLE_SUCCESS;
                        }
                        PlayerService service = serviceManager.getService(player.getUniqueId());
                        if (service == null || !service.getTier().includesBlocks() || service.getState() != ServiceState.ACTIVE) {
                            lang.send(player, "service-not-active");
                            return Command.SINGLE_SUCCESS;
                        }
                        guiListener.getBlockPickerGui().open(player);
                        return Command.SINGLE_SUCCESS;
                    }))
                    // /builder pause
                    .then(Commands.literal("pause").executes(ctx -> {
                        if (!(ctx.getSource().getSender() instanceof Player player)) return Command.SINGLE_SUCCESS;
                        if (!player.hasPermission("buildersdream.use")) {
                            lang.send(player, "no-permission");
                            return Command.SINGLE_SUCCESS;
                        }
                        serviceManager.pauseService(player);
                        return Command.SINGLE_SUCCESS;
                    }))
                    // /builder resume
                    .then(Commands.literal("resume").executes(ctx -> {
                        if (!(ctx.getSource().getSender() instanceof Player player)) return Command.SINGLE_SUCCESS;
                        if (!player.hasPermission("buildersdream.use")) {
                            lang.send(player, "no-permission");
                            return Command.SINGLE_SUCCESS;
                        }
                        serviceManager.resumeService(player);
                        return Command.SINGLE_SUCCESS;
                    }))
                    // /builder cancel
                    .then(Commands.literal("cancel").executes(ctx -> {
                        if (!(ctx.getSource().getSender() instanceof Player player)) return Command.SINGLE_SUCCESS;
                        if (!player.hasPermission("buildersdream.use")) {
                            lang.send(player, "no-permission");
                            return Command.SINGLE_SUCCESS;
                        }
                        serviceManager.cancelService(player);
                        return Command.SINGLE_SUCCESS;
                    }))
                    // /builder status
                    .then(Commands.literal("status").executes(ctx -> {
                        if (!(ctx.getSource().getSender() instanceof Player player)) return Command.SINGLE_SUCCESS;
                        if (!player.hasPermission("buildersdream.use")) {
                            lang.send(player, "no-permission");
                            return Command.SINGLE_SUCCESS;
                        }
                        PlayerService service = serviceManager.getService(player.getUniqueId());
                        if (service == null) {
                            lang.send(player, "service-not-active");
                            return Command.SINGLE_SUCCESS;
                        }
                        lang.send(player, "service-timer",
                                "{remaining}", service.getRemainingFormatted());
                        return Command.SINGLE_SUCCESS;
                    }))
                    // /builder search <query> — open search results for the given text
                    .then(Commands.literal("search")
                            .then(Commands.argument("query", StringArgumentType.greedyString())
                                    .executes(ctx -> {
                                        if (!(ctx.getSource().getSender() instanceof Player player)) return Command.SINGLE_SUCCESS;
                                        if (!player.hasPermission("buildersdream.use")) {
                                            lang.send(player, "no-permission");
                                            return Command.SINGLE_SUCCESS;
                                        }
                                        String query = StringArgumentType.getString(ctx, "query");
                                        guiListener.openSearchResults(player, query);
                                        return Command.SINGLE_SUCCESS;
                                    })))
                    // /builder reload (admin)
                    .then(Commands.literal("reload")
                            .requires(src -> src.getSender().hasPermission("buildersdream.admin"))
                            .executes(ctx -> {
                                plugin.reloadConfig();
                                config.reload(plugin.getConfig());
                                lang.reload();

                                // Reapply effects to all online players with active services
                                // so new config values (e.g. haste level) take effect immediately
                                for (Map.Entry<UUID, PlayerService> entry : serviceManager.getActiveServices().entrySet()) {
                                    Player target = Bukkit.getPlayer(entry.getKey());
                                    if (target != null && target.isOnline()
                                            && entry.getValue().getState() == ServiceState.ACTIVE) {
                                        // no soft-landing grace: fly comes right back
                                        serviceManager.removeEffects(target, false);
                                        serviceManager.applyEffects(target, entry.getValue());
                                    }
                                }

                                if (ctx.getSource().getSender() instanceof Player player) {
                                    lang.send(player, "admin-reload");
                                } else {
                                    plugin.getLogger().info("Configuration reloaded.");
                                }
                                return Command.SINGLE_SUCCESS;
                            }))
                    // /builder forcecancel <player> (admin)
                    .then(Commands.literal("forcecancel")
                            .requires(src -> src.getSender().hasPermission("buildersdream.admin"))
                            .then(Commands.argument("player", StringArgumentType.word())
                                    .suggests((ctx, sb) -> {
                                        // Suggest online player names
                                        String input = sb.getRemaining().toLowerCase();
                                        for (Player p : Bukkit.getOnlinePlayers()) {
                                            if (p.getName().toLowerCase().startsWith(input)) {
                                                sb.suggest(p.getName());
                                            }
                                        }
                                        return sb.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        String targetName = StringArgumentType.getString(ctx, "player");
                                        Player target = Bukkit.getPlayerExact(targetName);
                                        Player sender = ctx.getSource().getSender() instanceof Player p ? p : null;

                                        if (target == null) {
                                            if (sender != null) lang.send(sender, "player-not-found");
                                            return Command.SINGLE_SUCCESS;
                                        }

                                        if (!serviceManager.hasActiveService(target.getUniqueId())) {
                                            if (sender != null) lang.send(sender, "admin-no-service",
                                                    "{player}", target.getName());
                                            return Command.SINGLE_SUCCESS;
                                        }

                                        serviceManager.forceCancelService(target.getUniqueId());
                                        if (sender != null) {
                                            lang.send(sender, "admin-force-cancel",
                                                    "{player}", target.getName());
                                        }
                                        return Command.SINGLE_SUCCESS;
                                    })))
                    // /builder inspect <player> (admin)
                    .then(Commands.literal("inspect")
                            .requires(src -> src.getSender().hasPermission("buildersdream.admin"))
                            .then(Commands.argument("player", StringArgumentType.word())
                                    .suggests((ctx, sb) -> {
                                        String input = sb.getRemaining().toLowerCase();
                                        for (Player p : Bukkit.getOnlinePlayers()) {
                                            if (p.getName().toLowerCase().startsWith(input)) {
                                                sb.suggest(p.getName());
                                            }
                                        }
                                        return sb.buildFuture();
                                    })
                                    .executes(ctx -> {
                                        String targetName = StringArgumentType.getString(ctx, "player");
                                        Player target = Bukkit.getPlayerExact(targetName);
                                        Player sender = ctx.getSource().getSender() instanceof Player p ? p : null;

                                        if (target == null) {
                                            if (sender != null) lang.send(sender, "player-not-found");
                                            return Command.SINGLE_SUCCESS;
                                        }

                                        PlayerService service = serviceManager.getService(target.getUniqueId());
                                        if (service == null) {
                                            if (sender != null) lang.send(sender, "admin-no-service",
                                                    "{player}", target.getName());
                                            return Command.SINGLE_SUCCESS;
                                        }

                                        String tierName = service.getTier().name();
                                        String remaining = service.getRemainingFormatted();
                                        String pauses = service.getPausesUsed() + "/" +
                                                config.getTierMaxPauses(service.getTier());
                                        String state = service.getState().name();

                                        if (sender != null) {
                                            lang.send(sender, "admin-inspect",
                                                    "{player}", target.getName(),
                                                    "{tier}", tierName,
                                                    "{remaining}", remaining,
                                                    "{pauses}", pauses,
                                                    "{state}", state);
                                        }
                                        return Command.SINGLE_SUCCESS;
                                    })));

            commands.register(builder.build(), "BuildersDream main command",
                    java.util.List.of("bd", "bdream"));
        });
    }
}


