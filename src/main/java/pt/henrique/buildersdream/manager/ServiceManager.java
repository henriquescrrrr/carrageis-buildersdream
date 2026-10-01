package pt.henrique.buildersdream.manager;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import pt.henrique.buildersdream.BuildersDream;
import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.config.LangManager;
import pt.henrique.buildersdream.economy.EconomyManager;
import pt.henrique.buildersdream.hook.PlayerSettingsHook;
import pt.henrique.buildersdream.model.BlockCategory;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;
import pt.henrique.buildersdream.model.ServiceTier;
import pt.henrique.buildersdream.storage.DatabaseManager;
import pt.henrique.buildersdream.util.Money;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Core service manager for BuildersDream.
 * <p>
 * Manages all active player services: purchasing, pausing, resuming, cancelling,
 * expiring, and applying/removing effects. Runs a tick task every second to check
 * for expired services and display timer info based on player preferences.
 */
public class ServiceManager {

    private final BuildersDream plugin;
    private final ConfigManager config;
    private final LangManager lang;
    private final EconomyManager economy;
    private final DatabaseManager db;
    private final BlockTracker blockTracker;
    private final PlayerSettingsHook settingsHook;
    private final RecentBlocksManager recentBlocks;

    /** The PDC key for dream items */
    private final NamespacedKey dreamItemKey;

    /** The PDC key marking the block-menu hotbar opener item */
    private final NamespacedKey menuItemKey;

    /** All active/paused services, keyed by player UUID */
    private final Map<UUID, PlayerService> activeServices = new ConcurrentHashMap<>();

    /** Players who have already been warned about expiry (< 10 minutes) */
    private final Set<UUID> expiryWarned = ConcurrentHashMap.newKeySet();

    /**
     * Players with a purchase in flight. The balance check and withdrawal are async, so
     * without this guard a player could fire a second purchase (e.g. reopen /builder and
     * click buy again before the first completes) and be charged twice for one service.
     */
    private final Set<UUID> pendingPurchases = ConcurrentHashMap.newKeySet();

    /** The repeating tick task (1-second interval) */
    private BukkitTask tickTask;

    /** The periodic autosave task (crash safety for running timers) */
    private BukkitTask autosaveTask;

    /**
     * Consulted before granting fly, so a resume/purchase can't hand flight back to a
     * player whose fly is currently locked by combat. Wired to
     * {@link pt.henrique.buildersdream.listener.CombatFlyListener#isFlyBlocked}.
     */
    private Predicate<UUID> flyBlocked = uuid -> false;

    /**
     * Invoked whenever service effects are applied (purchase, resume, join), so mobs
     * already chasing the player can be told to stand down the moment the service
     * (re)activates. Wired to
     * {@link pt.henrique.buildersdream.listener.MobTargetListener#clearHostileTargets}.
     */
    private Consumer<Player> hostileTargetClearer = player -> {};

    /**
     * Constructs the ServiceManager.
     *
     * @param plugin       the main plugin instance
     * @param config       the config manager
     * @param lang         the language manager
     * @param economy      the economy manager
     * @param db           the database manager
     * @param blockTracker the block tracker
     * @param settingsHook the PlayerSettings hook for player preferences
     */
    public ServiceManager(BuildersDream plugin, ConfigManager config, LangManager lang,
                          EconomyManager economy, DatabaseManager db, BlockTracker blockTracker,
                          PlayerSettingsHook settingsHook, RecentBlocksManager recentBlocks) {
        this.plugin = plugin;
        this.config = config;
        this.lang = lang;
        this.economy = economy;
        this.db = db;
        this.blockTracker = blockTracker;
        this.settingsHook = settingsHook;
        this.recentBlocks = recentBlocks;
        this.dreamItemKey = new NamespacedKey(plugin, "dream_item");
        this.menuItemKey = new NamespacedKey(plugin, "menu_item");
    }

    // ──────────────────────────────────────────────────────────────
    // Initialization
    // ──────────────────────────────────────────────────────────────

    /**
     * Loads all active/paused services from the database into memory.
     */
    public void loadActiveServices() {
        Map<UUID, PlayerService> loaded = db.loadActiveServices();
        activeServices.putAll(loaded);
        plugin.getLogger().info("[ServiceManager] Loaded " + loaded.size() + " active service(s) from database.");
    }

    /**
     * Starts the 1-second tick task that checks for expired services, plus a 5-minute
     * autosave so a server crash (no onDisable) can't cost players their remaining time.
     */
    public void startTickTask() {
        tickTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        autosaveTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::autosaveAll, 6000L, 6000L);
    }

    /**
     * Stops the tick task. Called on plugin disable.
     */
    public void stopTickTask() {
        if (tickTask != null) {
            tickTask.cancel();
            tickTask = null;
        }
        if (autosaveTask != null) {
            autosaveTask.cancel();
            autosaveTask = null;
        }
    }

    /**
     * Registers the combat fly-lock check (see {@link #flyBlocked}).
     */
    public void setFlyBlockedCheck(Predicate<UUID> check) {
        this.flyBlocked = check;
    }

    /**
     * Registers the hostile-target sweep run on service activation (see
     * {@link #hostileTargetClearer}).
     */
    public void setHostileTargetClearer(Consumer<Player> clearer) {
        this.hostileTargetClearer = clearer;
    }

    // ──────────────────────────────────────────────────────────────
    // Tick task — runs every second
    // ──────────────────────────────────────────────────────────────

    /**
     * Checks all active services: expires finished ones, displays timer info,
     * and sends expiry warnings based on player preferences.
     */
    private void tick() {
        for (Map.Entry<UUID, PlayerService> entry : activeServices.entrySet()) {
            UUID uuid = entry.getKey();
            PlayerService service = entry.getValue();

            // Only tick active (non-paused) services
            if (service.getState() != ServiceState.ACTIVE) continue;

            // Check expiry
            if (service.isExpired()) {
                Player player = plugin.getServer().getPlayer(uuid);
                expireService(uuid, player);
                expiryWarned.remove(uuid);
                continue;
            }

            // The rest requires the player to be online
            Player player = plugin.getServer().getPlayer(uuid);
            if (player == null || !player.isOnline()) continue;

            long remainingMs = service.getEffectiveRemainingMs();

            // ── Timer display (respects player preference) ──
            boolean globalActionbar = settingsHook.getSetting(uuid, "global.action-bar-messages", true);
            String display = settingsHook.getStringSetting(uuid, "buildersdream.timer-display", "actionbar");
            String remaining = service.getRemainingFormatted();

            switch (display) {
                case "actionbar" -> {
                    if (globalActionbar) {
                        lang.sendActionBar(player, "service-timer", "{remaining}", remaining);
                    }
                }
                case "bossbar" -> {
                    // BossBar handled externally if needed; send as actionbar fallback
                    if (globalActionbar) {
                        lang.sendActionBar(player, "service-timer", "{remaining}", remaining);
                    }
                }
                case "none" -> { /* Player disabled timer display */ }
            }

            // ── Expiry warning when < 10 minutes remain ──
            if (remainingMs < 10 * 60 * 1000L && !expiryWarned.contains(uuid)) {
                boolean warn = settingsHook.getSetting(uuid, "buildersdream.expiry-warning", true);
                if (warn) {
                    lang.send(player, "service-expiry-warning", "{remaining}", remaining);
                }
                expiryWarned.add(uuid);
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Service purchase
    // ──────────────────────────────────────────────────────────────

    /**
     * Attempts to purchase a service for a player. Checks balance async,
     * withdraws money, then creates the service.
     *
     * @param player the player buying the service
     * @param tier   the desired tier
     */
    public void purchaseService(Player player, ServiceTier tier) {
        UUID uuid = player.getUniqueId();

        // Check if already has an active service
        if (hasActiveService(uuid)) {
            lang.send(player, "service-already-active");
            return;
        }

        // Check if tier is enabled
        if (!config.isTierEnabled(tier)) {
            return;
        }

        // Guard against a concurrent second purchase (balance check + withdraw are async).
        if (!pendingPurchases.add(uuid)) {
            lang.send(player, "service-already-active");
            return;
        }

        double cost = config.getTierCost(tier);

        // Async balance check + withdraw — NEVER .join()
        economy.getBalance(uuid).thenAccept(balance -> {
            if (balance < cost) {
                // Back to main thread to send message
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                        pendingPurchases.remove(uuid);
                        if (player.isOnline()) {
                            lang.send(player, "service-not-enough-money",
                                    "{price}", Money.format(cost),
                                    "{balance}", Money.format(balance));
                        }
                });
                return;
            }

            // Withdraw
            economy.withdraw(uuid, cost).thenAccept(success -> {
                plugin.getServer().getScheduler().runTask(plugin, () -> {
                    pendingPurchases.remove(uuid);
                    if (!success) {
                        if (player.isOnline()) {
                            lang.send(player, "service-not-enough-money",
                                    "{price}", Money.format(cost),
                                    "{balance}", "N/A");
                        }
                        return;
                    }

                    // The withdraw is async — if the buyer logged out meanwhile, don't
                    // start a service that burns its timer with nobody there. Money back.
                    if (!player.isOnline()) {
                        economy.deposit(uuid, cost);
                        return;
                    }

                    // Create the service
                    long now = System.currentTimeMillis();
                    long durationMs = config.getTierDurationMs(tier);

                    PlayerService service = new PlayerService(uuid, tier, ServiceState.ACTIVE,
                            durationMs, 0, now, now);

                    activeServices.put(uuid, service);
                    persist(service);

                    // Apply effects
                    applyEffects(player, service);

                    // Get tier name from lang
                    String tierName = lang.getRaw(player,
                            tier == ServiceTier.CREATIVE ? "tier-creative" : "tier-fly-only");
                    String durationFormatted = config.getTierDurationHours(tier) + "h";

                    lang.send(player, "service-purchased",
                            "{tier}", tierName,
                            "{price}", Money.format(cost),
                            "{duration}", durationFormatted);

                    // Block-access shortcuts (Creative tier — the one with the block GUI):
                    // a hotbar opener item + a clickable chat link. Both per-player
                    // toggleable in PlayerSettings; the manage-menu slot (/builder) also
                    // always works.
                    if (tier.includesBlocks()) {
                        giveMenuItem(player);
                        if (settingsHook.getSetting(uuid, "buildersdream.chat-shortcut", true)) {
                            lang.send(player, "service-blocks-shortcut");
                        }
                    }
                });
            });
        });
    }

    // ──────────────────────────────────────────────────────────────
    // Service pause / resume
    // ──────────────────────────────────────────────────────────────

    /**
     * Pauses a player's active service using one of their pause slots.
     *
     * @param player the player
     * @return true if the pause was successful
     */
    public boolean pauseService(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerService service = activeServices.get(uuid);

        if (service == null || service.getState() != ServiceState.ACTIVE) {
            lang.send(player, "service-not-active");
            return false;
        }

        int maxPauses = config.getTierMaxPauses(service.getTier());
        if (service.getPausesUsed() >= maxPauses) {
            lang.send(player, "service-no-pauses",
                    "{max}", String.valueOf(maxPauses));
            return false;
        }

        // Pause — this increments pausesUsed internally
        service.pause();
        persist(service);
        removeEffects(player);
        // Pausing suspends the creative benefits entirely: strip the (now non-infinite)
        // dream items so they can't be placed, broken-and-kept, or otherwise exploited
        // while paused. The player re-grabs blocks on resume (recent-blocks grid makes
        // that one click). This also closes the "I paused and still had usable blocks" bug.
        cleanupItems(player);

        lang.send(player, "service-paused",
                "{remaining}", service.getRemainingFormatted(),
                "{pauses}", String.valueOf(maxPauses - service.getPausesUsed()));
        return true;
    }

    /**
     * Resumes a player's paused service.
     *
     * @param player the player
     * @return true if the resume was successful
     */
    public boolean resumeService(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerService service = activeServices.get(uuid);

        if (service == null || service.getState() != ServiceState.PAUSED) {
            lang.send(player, "service-not-active");
            return false;
        }

        service.resume();
        persist(service);
        applyEffects(player, service);
        // Hand back the block-menu opener that was stripped on pause (Creative tier).
        giveMenuItem(player);

        lang.send(player, "service-resumed",
                "{remaining}", service.getRemainingFormatted());
        return true;
    }

    // ──────────────────────────────────────────────────────────────
    // Service cancel / expire
    // ──────────────────────────────────────────────────────────────

    /**
     * Cancels a player's service. No refund. Cleans up items and effects.
     *
     * @param player the player
     * @return true if a service was cancelled
     */
    public boolean cancelService(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerService service = activeServices.remove(uuid);

        if (service == null) {
            lang.send(player, "service-not-active");
            return false;
        }

        service.setState(ServiceState.CANCELLED);
        db.deleteService(uuid);
        expiryWarned.remove(uuid);
        recentBlocks.clear(uuid);
        removeEffects(player);
        cleanupItems(player);

        lang.send(player, "service-cancelled");
        return true;
    }

    /**
     * Force-cancels a service for a player (admin command).
     *
     * @param uuid the target player's UUID
     */
    public void forceCancelService(UUID uuid) {
        PlayerService service = activeServices.remove(uuid);
        if (service != null) {
            service.setState(ServiceState.CANCELLED);
            db.deleteService(uuid);
            expiryWarned.remove(uuid);
            recentBlocks.clear(uuid);

            Player player = plugin.getServer().getPlayer(uuid);
            if (player != null) {
                removeEffects(player);
                cleanupItems(player);
            }
        }
    }

    /**
     * Expires a service (timer ran out). Cleans up and notifies the player.
     *
     * @param uuid   the player's UUID
     * @param player the player (may be null if offline)
     */
    public void expireService(UUID uuid, Player player) {
        PlayerService service = activeServices.remove(uuid);
        if (service == null) return;

        service.setState(ServiceState.EXPIRED);
        db.deleteService(uuid);
        expiryWarned.remove(uuid);
        recentBlocks.clear(uuid);

        if (player != null) {
            removeEffects(player);
            cleanupItems(player);
            lang.send(player, "service-expired");
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Effects management
    // ──────────────────────────────────────────────────────────────

    /**
     * Applies the service effects (fly, haste) to a player.
     *
     * @param player  the player
     * @param service the active service
     */
    public void applyEffects(Player player, PlayerService service) {
        // The combat lock wins over everything: a pause→resume (or fresh purchase)
        // during the combat clean period must not hand flight back early.
        if (service.getTier().includesFly() && !flyBlocked.test(player.getUniqueId())) {
            player.setAllowFlight(true);
            player.setFlying(true);
        }
        if (service.getTier().includesHaste()) {
            int level = config.getHasteLevel();
            player.addPotionEffect(new PotionEffect(
                    PotionEffectType.HASTE, Integer.MAX_VALUE, level, false, false, true));
        }
        // Creative-style mob apathy: mobs that were already chasing this player when
        // the service (re)activated keep their target until told otherwise — the
        // target listener only sees NEW acquisitions. Sweep them here (any tier).
        hostileTargetClearer.accept(player);
    }

    /**
     * Removes all service effects (fly, haste) from a player, with a soft-landing
     * grace if they were flying.
     *
     * @param player the player
     */
    public void removeEffects(Player player) {
        removeEffects(player, true);
    }

    /**
     * Removes all service effects (fly, haste) from a player.
     *
     * @param player      the player
     * @param softLanding when true and the player was flying, applies 30s of Slow
     *                    Falling — expiry/cancel/pause used to yank flight mid-air
     *                    and turn the timer into a guaranteed death drop. Pass false
     *                    only when effects are reapplied immediately (config reload).
     */
    public void removeEffects(Player player, boolean softLanding) {
        // Creative/spectator flight belongs to the gamemode (admins!), not to us.
        GameMode gm = player.getGameMode();
        if (gm != GameMode.CREATIVE && gm != GameMode.SPECTATOR) {
            boolean wasFlying = player.isFlying();
            player.setAllowFlight(false);
            player.setFlying(false);
            if (softLanding && wasFlying) {
                player.addPotionEffect(new PotionEffect(
                        PotionEffectType.SLOW_FALLING, 30 * 20, 0, false, false, true));
            }
        }
        player.removePotionEffect(PotionEffectType.HASTE);
    }

    // ──────────────────────────────────────────────────────────────
    // Item cleanup
    // ──────────────────────────────────────────────────────────────

    /**
     * Removes all dream-tagged items from a player's inventory, armor, offhand, and ender chest.
     *
     * @param player the player to clean
     */
    public void cleanupItems(Player player) {
        // Main inventory
        for (int i = 0; i < player.getInventory().getSize(); i++) {
            ItemStack item = player.getInventory().getItem(i);
            if (isDreamItem(item)) {
                player.getInventory().setItem(i, null);
            }
        }

        // Armor slots
        ItemStack[] armor = player.getInventory().getArmorContents();
        boolean armorChanged = false;
        for (int i = 0; i < armor.length; i++) {
            if (isDreamItem(armor[i])) {
                armor[i] = null;
                armorChanged = true;
            }
        }
        if (armorChanged) {
            player.getInventory().setArmorContents(armor);
        }

        // Offhand
        if (isDreamItem(player.getInventory().getItemInOffHand())) {
            player.getInventory().setItemInOffHand(null);
        }

        // Cursor — an expiry/cancel can hit while the player is dragging an item
        // around an open inventory; that item lives on the cursor, not in a slot.
        if (isDreamItem(player.getItemOnCursor())) {
            player.setItemOnCursor(null);
        }

        // Own 2×2 crafting grid — those slots belong to the open view, NOT to the
        // PlayerInventory, so items parked there used to ride out a pause/expiry.
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top.getType() == InventoryType.CRAFTING) {
            for (int i = 0; i < top.getSize(); i++) {
                if (isDreamItem(top.getItem(i))) {
                    top.setItem(i, null);
                }
            }
        }

        // Ender Chest (if configured)
        if (config.isCleanEnderChest()) {
            Inventory ec = player.getEnderChest();
            for (int i = 0; i < ec.getSize(); i++) {
                if (isDreamItem(ec.getItem(i))) {
                    ec.setItem(i, null);
                }
            }
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Block giving (shared by category / search / recent-blocks clicks)
    // ──────────────────────────────────────────────────────────────

    /**
     * Hands a player a dream-tagged stack of the given block, recording it in their
     * recent-blocks list. The player keeps exactly one stack per block type: if they
     * already hold this block, it's topped back up to a full stack instead of adding
     * a duplicate (the blocks are effectively infinite anyway).
     * <p>
     * No-ops (returns false) unless the player has an ACTIVE Creative service and the
     * material is a legitimate, non-excluded block — so this can never be used to
     * conjure banned items.
     *
     * @param player the player
     * @param mat    the block material to give
     * @return true if a block was given / topped up
     */
    public boolean giveDreamBlock(Player player, Material mat) {
        UUID uuid = player.getUniqueId();
        PlayerService service = activeServices.get(uuid);
        if (service == null || service.getState() != ServiceState.ACTIVE
                || !service.getTier().includesBlocks()) {
            return false;
        }
        if (mat == null || !mat.isBlock() || !mat.isItem() || BlockCategory.isExcluded(mat)) {
            return false; // safety: never hand out excluded / non-item materials
        }

        int max = Math.max(1, mat.getMaxStackSize());

        // Already holding this dream block? Top it up rather than adding a second stack.
        for (ItemStack invItem : player.getInventory().getContents()) {
            if (invItem != null && invItem.getType() == mat && isDreamItem(invItem)) {
                // Ceiling from the stack, not the material: since 26.1 a count above the
                // stack's own max_stack_size makes the whole stack read as empty.
                int stackMax = Math.max(1, invItem.getMaxStackSize());
                if (invItem.getAmount() < stackMax) {
                    invItem.setAmount(stackMax);
                }
                recentBlocks.record(uuid, mat);
                return true;
            }
        }

        player.getInventory().addItem(buildDreamBlock(player, mat, max));
        recentBlocks.record(uuid, mat);
        return true;
    }

    /**
     * Creative-parity pick-block: puts a dream-tagged stack of the given block into the
     * given hotbar slot and selects it, mirroring what vanilla does for creative players
     * when the picked item isn't in the inventory.
     * <p>
     * Behaviour, in order:
     * <ul>
     *   <li>If a dream stack of this block already exists in the main inventory, that
     *       stack is topped up and brought to the hand (selected in place if it's on the
     *       hotbar, otherwise swapped into {@code targetSlot}) — no new item is created.</li>
     *   <li>Otherwise a fresh dream stack is minted into {@code targetSlot}. A dream item
     *       sitting there is simply replaced (it's an infinite copy — nothing is lost);
     *       a REAL item (or the block-menu opener) is relocated to the first free slot
     *       first. With no free slot, nothing is given and {@code false} is returned.</li>
     * </ul>
     * Applies the exact same service and material gate as {@link #giveDreamBlock} — an
     * ACTIVE service with blocks and a legitimate, non-excluded block material — so the
     * pick shortcut can never conjure anything the picker GUI wouldn't hand out.
     *
     * @param player     the player
     * @param mat        the block material to give (the ITEM form, already mapped from
     *                   wall/crop variants by the caller)
     * @param targetSlot the hotbar slot (0-8) the stack should end up in
     * @return true if a block was given / brought to the hand
     */
    public boolean pickDreamBlock(Player player, Material mat, int targetSlot) {
        UUID uuid = player.getUniqueId();
        PlayerService service = activeServices.get(uuid);
        if (service == null || service.getState() != ServiceState.ACTIVE
                || !service.getTier().includesBlocks()) {
            return false;
        }
        if (mat == null || mat.isAir() || !mat.isBlock() || !mat.isItem()
                || BlockCategory.isExcluded(mat)) {
            return false; // safety: never hand out excluded / non-item materials
        }
        if (targetSlot < 0 || targetSlot > 8) {
            return false; // hotbar only — the pick event guarantees 0-8, keep the guard
        }

        var inv = player.getInventory();
        int max = Math.max(1, mat.getMaxStackSize());

        // Vanilla's own slot search never matches dream items (extra components), so
        // find an existing dream stack ourselves and bring IT to the hand instead of
        // minting a duplicate. Same 0-35 range vanilla scans for picks.
        for (int i = 0; i < 36; i++) {
            ItemStack existing = inv.getItem(i);
            if (existing == null || existing.getType() != mat || !isDreamItem(existing)) continue;

            int stackMax = Math.max(1, existing.getMaxStackSize()); // see giveDreamBlock
            if (existing.getAmount() < stackMax) {
                existing.setAmount(stackMax); // top up, like giveDreamBlock
            }
            if (i < 9) {
                inv.setHeldItemSlot(i);       // already on the hotbar — just select it
            } else {
                ItemStack occupant = inv.getItem(targetSlot);
                inv.setItem(targetSlot, existing);
                inv.setItem(i, occupant);      // swap (vanilla pickSlot behaviour)
                inv.setHeldItemSlot(targetSlot);
            }
            recentBlocks.record(uuid, mat);
            return true;
        }

        // Mint a fresh dream stack into the target slot.
        ItemStack occupant = inv.getItem(targetSlot);
        if (occupant != null && (!isDreamItem(occupant) || isMenuItem(occupant))) {
            // A real item (or the menu opener) is in the way — relocate it. Plain dream
            // blocks are overwritten instead: they're free copies, nothing is lost.
            int free = inv.firstEmpty();
            if (free == -1) {
                return false; // inventory full — caller tells the player
            }
            inv.setItem(free, occupant);
        }
        inv.setItem(targetSlot, buildDreamBlock(player, mat, max));
        inv.setHeldItemSlot(targetSlot);
        recentBlocks.record(uuid, mat);
        return true;
    }

    /**
     * Builds a dream-tagged ItemStack for a block, with a clean white display name.
     */
    private ItemStack buildDreamBlock(Player player, Material mat, int amount) {
        ItemStack stack = new ItemStack(mat, amount);
        ItemMeta meta = stack.getItemMeta();
        meta.getPersistentDataContainer().set(dreamItemKey, PersistentDataType.BYTE, (byte) 1);
        meta.displayName(MiniMessage.miniMessage()
                .deserialize("<white>" + BlockCategory.displayName(mat))
                .decoration(TextDecoration.ITALIC, false));
        stack.setItemMeta(meta);
        return stack;
    }

    /**
     * Removes every dream block from the player's inventory (main, armor, offhand)
     * but keeps the block-menu opener so the player can still reopen the picker.
     * Used by the GUI trash slot's "delete all" action.
     *
     * @param player the player
     * @return the number of item units removed
     */
    public int clearDreamBlocks(Player player) {
        int removed = 0;
        var inv = player.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (isDreamItem(item) && !isMenuItem(item)) {
                removed++; // count stacks, not units — reads better in the message
                inv.setItem(i, null);
            }
        }
        return removed;
    }

    // ──────────────────────────────────────────────────────────────
    // Queries
    // ──────────────────────────────────────────────────────────────

    /**
     * @param uuid the player's UUID
     * @return the player's active service, or null
     */
    public PlayerService getService(UUID uuid) {
        return activeServices.get(uuid);
    }

    /**
     * @param uuid the player's UUID
     * @return true if the player has an active or paused service
     */
    public boolean hasActiveService(UUID uuid) {
        return activeServices.containsKey(uuid);
    }

    /**
     * Checks if an ItemStack is tagged as a dream item.
     *
     * @param item the item to check (may be null)
     * @return true if the item has the dream_item PDC tag
     */
    public boolean isDreamItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(dreamItemKey, PersistentDataType.BYTE);
    }

    /**
     * @return the NamespacedKey for the dream_item PDC tag
     */
    public NamespacedKey getDreamItemKey() {
        return dreamItemKey;
    }

    // ──────────────────────────────────────────────────────────────
    // Block-menu hotbar item (shortcut to the block picker)
    // ──────────────────────────────────────────────────────────────

    /**
     * Gives the player the block-menu hotbar item (right-click opens the block
     * picker), if the per-player "block-menu-item" preference is enabled, the
     * player's tier includes the block GUI, and they don't already have one.
     * <p>
     * The item is dream-tagged so the existing item protections (no drop/move/
     * craft) and {@link #cleanupItems} (removed on expiry/cancel/death) apply
     * automatically. A second {@code menu_item} tag identifies it as the opener.
     *
     * @param player the player to give the item to
     */
    public void giveMenuItem(Player player) {
        UUID uuid = player.getUniqueId();
        PlayerService service = activeServices.get(uuid);
        if (service == null || !service.getTier().includesBlocks()) return;
        if (!settingsHook.getSetting(uuid, "buildersdream.block-menu-item", true)) return;

        // Don't hand out a second opener
        for (ItemStack existing : player.getInventory().getContents()) {
            if (isMenuItem(existing)) return;
        }

        ItemStack item = new ItemStack(Material.NETHER_STAR);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(dreamItemKey, PersistentDataType.BYTE, (byte) 1);
        meta.getPersistentDataContainer().set(menuItemKey, PersistentDataType.BYTE, (byte) 1);

        MiniMessage mm = MiniMessage.miniMessage();
        meta.displayName(mm.deserialize(lang.getRaw(player, "menu-item-name"))
                .decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        for (String line : lang.getRaw(player, "menu-item-lore").split("\\n")) {
            lore.add(mm.deserialize(line).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lore);
        item.setItemMeta(meta);

        player.getInventory().addItem(item);
    }

    /**
     * @param item the item to check (may be null)
     * @return true if the item is the block-menu opener (has the menu_item PDC tag)
     */
    public boolean isMenuItem(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                .has(menuItemKey, PersistentDataType.BYTE);
    }

    /**
     * @return the NamespacedKey for the menu_item PDC tag
     */
    public NamespacedKey getMenuItemKey() {
        return menuItemKey;
    }

    /**
     * @return the map of all active services (for diagnostics/admin)
     */
    public Map<UUID, PlayerService> getActiveServices() {
        return activeServices;
    }

    /**
     * Persists a single service to the database (async).
     * Used when a player quits to save their remaining time.
     *
     * @param service the service to save
     */
    public void saveServiceToDb(PlayerService service) {
        persist(service);
    }

    /**
     * Saves all active services to the database. Called on plugin disable.
     */
    public void saveAllServices() {
        for (Map.Entry<UUID, PlayerService> entry : activeServices.entrySet()) {
            persist(entry.getValue());
        }
        plugin.getLogger().info("[ServiceManager] Saved " + activeServices.size() + " service(s) to database.");
    }

    // ──────────────────────────────────────────────────────────────
    // Persistence internals
    // ──────────────────────────────────────────────────────────────

    /**
     * Persists a frozen snapshot of the service (see {@link #frozenSnapshot}).
     */
    private void persist(PlayerService service) {
        db.saveService(frozenSnapshot(service));
    }

    /**
     * Builds a frozen copy for persistence: the remaining time is materialized and the
     * timer sentinel ({@code lastResumedAt = 0}) is set. Every DB row is stored in this
     * form so that (a) a crash can never bill players for server downtime — on load the
     * timer only restarts when they actually join — and (b) the async DB thread never
     * reads live, mutable service fields.
     */
    private PlayerService frozenSnapshot(PlayerService service) {
        return new PlayerService(service.getPlayerUuid(), service.getTier(), service.getState(),
                service.getEffectiveRemainingMs(), service.getPausesUsed(),
                service.getStartedAt(), 0L);
    }

    /**
     * Periodic crash-safety save of every live service (5-minute interval).
     */
    private void autosaveAll() {
        for (PlayerService service : activeServices.values()) {
            persist(service);
        }
    }
}

