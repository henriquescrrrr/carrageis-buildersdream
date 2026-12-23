package pt.henrique.buildersdream.model;

import org.bukkit.Material;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Enum of block categories for the BuildersDream block picker GUI.
 * Each category contains a curated list of building blocks.
 * <p>
 * Dangerous / exploit-risk blocks are explicitly excluded from ALL categories.
 */
public enum BlockCategory {

    WOOD("category-wood", Material.OAK_LOG),
    STONE("category-stone", Material.STONE),
    CONCRETE("category-concrete", Material.WHITE_CONCRETE),
    GLASS("category-glass", Material.GLASS),
    WOOL("category-wool", Material.WHITE_WOOL),
    NATURE("category-nature", Material.GRASS_BLOCK),
    DECORATION("category-decoration", Material.LANTERN),
    STAIRS_SLABS("category-stairs-slabs", Material.OAK_STAIRS),
    FENCES_WALLS("category-fences-walls", Material.OAK_FENCE),
    DOORS("category-doors", Material.OAK_DOOR),
    REDSTONE("category-redstone", Material.REDSTONE_BLOCK),
    MISCELLANEOUS("category-miscellaneous", Material.CRAFTING_TABLE);

    private final String langKey;
    private final Material icon;
    private List<Material> blocks;

    /** Cached union of every category's blocks (de-duplicated), for the search feature. */
    private static List<Material> ALL_SEARCHABLE;

    BlockCategory(String langKey, Material icon) {
        this.langKey = langKey;
        this.icon = icon;
    }

    /**
     * @return the lang key for this category's display name
     */
    public String getLangKey() {
        return langKey;
    }

    /**
     * @return the Material used as the icon in the category selector GUI
     */
    public Material getIcon() {
        return icon;
    }

    /**
     * @return the list of blocks in this category (lazily initialized)
     */
    public List<Material> getBlocks() {
        if (blocks == null) {
            blocks = computeBlocks();
        }
        return blocks;
    }

    /**
     * Eagerly computes and caches the block list for every category.
     * <p>
     * {@link #computeBlocks()} scans the entire {@link Material} registry for several
     * categories. Doing that lazily means the very first time a player clicks a category
     * the scan runs on the main thread mid-click, which makes the menu feel slow to open.
     * Calling this once on plugin enable warms every cache up front (and single-threaded,
     * before any player can click), so opening a category is just a cheap array read.
     */
    public static void warmUp() {
        for (BlockCategory category : values()) {
            category.getBlocks();
        }
        getAllSearchable(); // build the search index up front too
    }

    // ──────────────────────────────────────────────────────────────
    // Block search (creative-style search bar)
    // ──────────────────────────────────────────────────────────────

    /**
     * Returns every block a player could obtain through the picker, de-duplicated
     * and sorted alphabetically. This is the search index — searching can only ever
     * surface blocks that are also browsable, so the same exclusions apply.
     *
     * @return the cached, immutable-ish union of all category blocks
     */
    public static List<Material> getAllSearchable() {
        if (ALL_SEARCHABLE == null) {
            LinkedHashSet<Material> set = new LinkedHashSet<>();
            for (BlockCategory category : values()) {
                set.addAll(category.getBlocks());
            }
            List<Material> list = new ArrayList<>(set);
            list.sort(Comparator.comparing(BlockCategory::displayName));
            ALL_SEARCHABLE = list;
        }
        return ALL_SEARCHABLE;
    }

    /**
     * Filters the searchable block list by a free-text query, matching against the
     * human-readable name (e.g. "oak pla" → Oak Planks). Case- and separator-insensitive.
     *
     * @param query the raw user query
     * @return matching materials, most-relevant (prefix matches) first
     */
    public static List<Material> search(String query) {
        String needle = normalize(query);
        if (needle.isEmpty()) return List.of();

        List<Material> prefix = new ArrayList<>();
        List<Material> contains = new ArrayList<>();
        for (Material mat : getAllSearchable()) {
            String name = normalize(displayName(mat));
            if (name.startsWith(needle)) {
                prefix.add(mat);
            } else if (name.contains(needle)) {
                contains.add(mat);
            }
        }
        prefix.addAll(contains); // prefix matches ranked first
        return prefix;
    }

    /** Lower-cases and strips separators so "oak_planks", "Oak Planks" and "oakplanks" all match. */
    private static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace("_", " ").trim();
    }

    /** Human-readable name for a material (DARK_OAK_PLANKS → "Dark Oak Planks"). */
    public static String displayName(Material mat) {
        String[] parts = mat.name().toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (!sb.isEmpty()) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.toString();
    }

    // ──────────────────────────────────────────────────────────────
    // Excluded blocks — NEVER appear in any category
    // ──────────────────────────────────────────────────────────────

    /**
     * Set of all materials that are explicitly banned from the block picker.
     * These include ores, valuable blocks, exploit-risk blocks, and creative-only blocks.
     */
    private static final Set<Material> EXCLUDED = Set.of(
            // Ore blocks
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.NETHER_GOLD_ORE, Material.NETHER_QUARTZ_ORE,
            Material.ANCIENT_DEBRIS,
            // Valuable blocks
            Material.DIAMOND_BLOCK, Material.EMERALD_BLOCK,
            Material.NETHERITE_BLOCK, Material.GOLD_BLOCK, Material.IRON_BLOCK,
            Material.COPPER_BLOCK, Material.RAW_IRON_BLOCK, Material.RAW_GOLD_BLOCK,
            Material.RAW_COPPER_BLOCK, Material.LAPIS_BLOCK, Material.COAL_BLOCK,
            // Oxidation/wax stages of the copper block — same 9-ingot value as COPPER_BLOCK
            Material.EXPOSED_COPPER, Material.WEATHERED_COPPER, Material.OXIDIZED_COPPER,
            Material.WAXED_COPPER_BLOCK, Material.WAXED_EXPOSED_COPPER,
            Material.WAXED_WEATHERED_COPPER, Material.WAXED_OXIDIZED_COPPER,
            // Exploit-risk blocks — item movement
            Material.HOPPER, Material.DROPPER, Material.DISPENSER, Material.CRAFTER,
            // Shulker boxes (all colors)
            Material.SHULKER_BOX,
            Material.WHITE_SHULKER_BOX, Material.ORANGE_SHULKER_BOX,
            Material.MAGENTA_SHULKER_BOX, Material.LIGHT_BLUE_SHULKER_BOX,
            Material.YELLOW_SHULKER_BOX, Material.LIME_SHULKER_BOX,
            Material.PINK_SHULKER_BOX, Material.GRAY_SHULKER_BOX,
            Material.LIGHT_GRAY_SHULKER_BOX, Material.CYAN_SHULKER_BOX,
            Material.PURPLE_SHULKER_BOX, Material.BLUE_SHULKER_BOX,
            Material.BROWN_SHULKER_BOX, Material.GREEN_SHULKER_BOX,
            Material.RED_SHULKER_BOX, Material.BLACK_SHULKER_BOX,
            // Other exploit-risk
            Material.ENDER_CHEST, Material.TNT,
            Material.COMMAND_BLOCK, Material.CHAIN_COMMAND_BLOCK, Material.REPEATING_COMMAND_BLOCK,
            Material.SPAWNER, Material.TRIAL_SPAWNER, Material.VAULT,
            Material.BEACON, Material.CONDUIT,
            Material.ENCHANTING_TABLE, Material.BREWING_STAND,
            Material.ANVIL, Material.CHIPPED_ANVIL, Material.DAMAGED_ANVIL,
            // Free wither summons — with picker soul sand this was a nether star machine
            Material.WITHER_SKELETON_SKULL,
            // Charged with (picker) glowstone it explodes outside the Nether: a grief bomb
            Material.RESPAWN_ANCHOR,
            // 26.2 geyser. A block entity (PotentSulfur extends TileState) that cycles
            // DRY/WET/DORMANT/ERUPTING/CONTINUOUS on its own over lava or under water with
            // magma below, and launches every entity above it. Free launch and grief device,
            // same reason as RESPAWN_ANCHOR
            Material.POTENT_SULFUR,
            // Grows REAL sculk (mineable for XP) whenever mobs die nearby
            Material.SCULK_CATALYST,
            // Harvestable for REAL honeycomb once bees move in
            Material.BEE_NEST, Material.BEEHIVE,
            // Breaking them spawns real silverfish — an infinite mob spammer
            Material.INFESTED_STONE, Material.INFESTED_COBBLESTONE,
            Material.INFESTED_STONE_BRICKS, Material.INFESTED_MOSSY_STONE_BRICKS,
            Material.INFESTED_CRACKED_STONE_BRICKS, Material.INFESTED_CHISELED_STONE_BRICKS,
            Material.INFESTED_DEEPSLATE,
            // Creative-only blocks
            Material.BEDROCK, Material.BARRIER, Material.LIGHT,
            Material.STRUCTURE_BLOCK, Material.JIGSAW,
            Material.STRUCTURE_VOID,
            // Misc dangerous
            Material.CHEST, Material.TRAPPED_CHEST, Material.BARREL,
            Material.FURNACE, Material.BLAST_FURNACE, Material.SMOKER,
            // Copper chests (1.21.9+) — containers, same policy as chests
            Material.COPPER_CHEST, Material.EXPOSED_COPPER_CHEST,
            Material.WEATHERED_COPPER_CHEST, Material.OXIDIZED_COPPER_CHEST,
            Material.WAXED_COPPER_CHEST, Material.WAXED_EXPOSED_COPPER_CHEST,
            Material.WAXED_WEATHERED_COPPER_CHEST, Material.WAXED_OXIDIZED_COPPER_CHEST,
            // Shelves (1.21.9+) store real items: a tracked dream shelf would destroy
            // its contents on break (drop suppression), and none of the item-guards
            // cover it — keep the whole family out
            Material.OAK_SHELF, Material.SPRUCE_SHELF, Material.BIRCH_SHELF,
            Material.JUNGLE_SHELF, Material.ACACIA_SHELF, Material.DARK_OAK_SHELF,
            Material.MANGROVE_SHELF, Material.CHERRY_SHELF, Material.PALE_OAK_SHELF,
            Material.BAMBOO_SHELF, Material.CRIMSON_SHELF, Material.WARPED_SHELF,
            Material.POPLAR_SHELF,
            // Stores a real disc; breaking a tracked dream jukebox would eat it
            Material.JUKEBOX,
            Material.BUDDING_AMETHYST
    );

    /**
     * @return true if the material is excluded from all categories
     */
    public static boolean isExcluded(Material mat) {
        return EXCLUDED.contains(mat);
    }

    // ──────────────────────────────────────────────────────────────
    // Block lists per category
    // ──────────────────────────────────────────────────────────────

    private List<Material> computeBlocks() {
        return switch (this) {
            case WOOD -> filterByNames(
                    // "_STEM"/"_HYPHAE" bring in the nether "logs/wood" (crimson/warped,
                    // stripped included — "STRIPPED_" is a prefix, so the old "_STRIPPED"
                    // pattern never matched anything). "_STEM" also picks up MUSHROOM_STEM.
                    "_LOG", "_WOOD", "_PLANKS", "_STEM", "_HYPHAE",
                    "_SIGN", "_HANGING_SIGN"
            );
            case STONE -> listOf(
                    Material.STONE, Material.COBBLESTONE, Material.MOSSY_COBBLESTONE,
                    Material.STONE_BRICKS, Material.MOSSY_STONE_BRICKS,
                    Material.CRACKED_STONE_BRICKS, Material.CHISELED_STONE_BRICKS,
                    Material.SMOOTH_STONE, Material.BRICKS,
                    Material.DEEPSLATE, Material.COBBLED_DEEPSLATE,
                    Material.POLISHED_DEEPSLATE, Material.DEEPSLATE_BRICKS,
                    Material.DEEPSLATE_TILES, Material.CHISELED_DEEPSLATE,
                    Material.CRACKED_DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_TILES,
                    // 26.4 ancient city block, no slab, stairs or wall of its own
                    Material.CHISELED_SOULSHALE,
                    Material.TUFF, Material.POLISHED_TUFF, Material.TUFF_BRICKS,
                    Material.CHISELED_TUFF, Material.CHISELED_TUFF_BRICKS,
                    Material.CALCITE, Material.CALCITE_PILLAR,
                    Material.POLISHED_CALCITE, Material.POLISHED_CALCITE_BRICKS,
                    Material.DRIPSTONE_BLOCK, Material.POINTED_DRIPSTONE,
                    // 26.2 stone families. Same shape as tuff and deepslate above:
                    // base / polished / bricks / chiseled, all pickaxe-mined and
                    // self-dropping. Slabs, stairs and walls arrive through
                    // STAIRS_SLABS and FENCES_WALLS on their own.
                    Material.SULFUR, Material.POLISHED_SULFUR,
                    Material.SULFUR_BRICKS, Material.CHISELED_SULFUR,
                    Material.CINNABAR, Material.POLISHED_CINNABAR,
                    Material.CINNABAR_BRICKS, Material.CHISELED_CINNABAR,
                    // Speleothem sibling of POINTED_DRIPSTONE, same tag, same handling
                    Material.SULFUR_SPIKE,
                    Material.PRISMARINE, Material.PRISMARINE_BRICKS, Material.DARK_PRISMARINE,
                    Material.PURPUR_BLOCK, Material.PURPUR_PILLAR,
                    Material.BLACKSTONE, Material.POLISHED_BLACKSTONE,
                    Material.POLISHED_BLACKSTONE_BRICKS, Material.CHISELED_POLISHED_BLACKSTONE,
                    Material.CRACKED_POLISHED_BLACKSTONE_BRICKS, Material.GILDED_BLACKSTONE,
                    Material.BASALT, Material.POLISHED_BASALT, Material.SMOOTH_BASALT,
                    Material.SANDSTONE, Material.CHISELED_SANDSTONE, Material.CUT_SANDSTONE,
                    Material.SMOOTH_SANDSTONE,
                    Material.RED_SANDSTONE, Material.CHISELED_RED_SANDSTONE,
                    Material.CUT_RED_SANDSTONE, Material.SMOOTH_RED_SANDSTONE,
                    Material.MUD_BRICKS, Material.END_STONE, Material.END_STONE_BRICKS,
                    Material.RESIN_BLOCK, Material.RESIN_BRICKS, Material.CHISELED_RESIN_BRICKS,
                    Material.QUARTZ_BLOCK, Material.CHISELED_QUARTZ_BLOCK,
                    Material.QUARTZ_PILLAR, Material.SMOOTH_QUARTZ,
                    Material.QUARTZ_BRICKS,
                    Material.ANDESITE, Material.POLISHED_ANDESITE,
                    Material.DIORITE, Material.POLISHED_DIORITE,
                    Material.GRANITE, Material.POLISHED_GRANITE
            );
            // "TERRACOTTA" (no underscore) also matches plain TERRACOTTA, which
            // "_TERRACOTTA" missed, plus the colored and glazed families.
            case CONCRETE -> filterByNames("_CONCRETE", "TERRACOTTA");
            case GLASS -> filterByNames("GLASS", "GLASS_PANE", "TINTED_GLASS");
            case WOOL -> filterByNames("_WOOL", "_CARPET");
            case NATURE -> listOf(
                    Material.DIRT, Material.COARSE_DIRT, Material.ROOTED_DIRT,
                    Material.GRASS_BLOCK, Material.DIRT_PATH, Material.PODZOL,
                    Material.MYCELIUM, Material.FARMLAND,
                    Material.SAND, Material.RED_SAND, Material.GRAVEL,
                    Material.CLAY, Material.MUD, Material.PACKED_MUD, Material.MUDDY_MANGROVE_ROOTS,
                    Material.MOSS_BLOCK, Material.MOSS_CARPET,
                    Material.SCULK, Material.SCULK_CATALYST, Material.SCULK_VEIN,
                    Material.SNOW_BLOCK, Material.SNOW_BRICKS, Material.SNOW, Material.POWDER_SNOW_BUCKET,
                    // Brittle ice cracks through EntityChangeBlock/BlockFade and icicles fall
                    // through EntityChangeBlock, all vetoed for tracked blocks
                    Material.ICE, Material.BRITTLE_ICE, Material.PACKED_ICE,
                    Material.PACKED_ICE_BRICKS, Material.CHISELED_PACKED_ICE, Material.BLUE_ICE,
                    Material.ICICLE, Material.ICE_CRYSTAL,
                    Material.HAY_BLOCK, Material.MELON, Material.PUMPKIN,
                    Material.BAMBOO_BLOCK, Material.STRIPPED_BAMBOO_BLOCK, Material.BAMBOO_MOSAIC,
                    Material.OAK_LEAVES, Material.SPRUCE_LEAVES, Material.BIRCH_LEAVES,
                    Material.JUNGLE_LEAVES, Material.ACACIA_LEAVES, Material.DARK_OAK_LEAVES,
                    Material.MANGROVE_LEAVES, Material.CHERRY_LEAVES, Material.AZALEA_LEAVES,
                    Material.FLOWERING_AZALEA_LEAVES, Material.PALE_OAK_LEAVES,
                    Material.RED_POPLAR_LEAVES, Material.ORANGE_POPLAR_LEAVES, Material.YELLOW_POPLAR_LEAVES,
                    Material.SOUL_SAND, Material.SOUL_SOIL,
                    Material.NETHERRACK, Material.NETHER_BRICKS, Material.RED_NETHER_BRICKS,
                    Material.CRACKED_NETHER_BRICKS, Material.CHISELED_NETHER_BRICKS,
                    Material.CRIMSON_NYLIUM, Material.WARPED_NYLIUM,
                    Material.WARPED_WART_BLOCK, Material.NETHER_WART_BLOCK,
                    Material.SHROOMLIGHT, Material.OCHRE_FROGLIGHT,
                    Material.VERDANT_FROGLIGHT, Material.PEARLESCENT_FROGLIGHT,
                    Material.MANGROVE_ROOTS,
                    // Grasses, ferns and ground cover (all static decorations)
                    Material.SHORT_GRASS, Material.TALL_GRASS, Material.FERN,
                    Material.LARGE_FERN, Material.BUSH, Material.DEAD_BUSH,
                    Material.FIREFLY_BUSH, Material.SHORT_DRY_GRASS, Material.TALL_DRY_GRASS,
                    Material.LEAF_LITTER, Material.RED_SHRUB,
                    // Saplings & azaleas — tree growth from a tracked base is vetoed
                    // by BlockProtectionListener's StructureGrowEvent guard
                    Material.OAK_SAPLING, Material.SPRUCE_SAPLING, Material.BIRCH_SAPLING,
                    Material.JUNGLE_SAPLING, Material.ACACIA_SAPLING, Material.DARK_OAK_SAPLING,
                    Material.CHERRY_SAPLING, Material.PALE_OAK_SAPLING, Material.MANGROVE_PROPAGULE,
                    Material.POPLAR_SAPLING,
                    Material.AZALEA, Material.FLOWERING_AZALEA,
                    // Mushrooms & nether flora (huge growth = StructureGrow, spread = BlockSpread,
                    // both vetoed for tracked sources)
                    Material.BROWN_MUSHROOM, Material.RED_MUSHROOM, Material.SHELF_MUSHROOM,
                    Material.BROWN_MUSHROOM_BLOCK, Material.RED_MUSHROOM_BLOCK,
                    Material.CRIMSON_FUNGUS, Material.WARPED_FUNGUS, Material.NETHER_SPROUTS,
                    Material.CRIMSON_ROOTS, Material.WARPED_ROOTS,
                    // Growing plants — new segments from a tracked base are vetoed by the
                    // BlockGrowEvent guard in BlockProtectionListener
                    Material.SUGAR_CANE, Material.CACTUS, Material.BAMBOO, Material.KELP,
                    // Water & wetland decorations
                    Material.SEAGRASS, Material.LILY_PAD, Material.SEA_PICKLE,
                    Material.SPORE_BLOSSOM, Material.BIG_DRIPLEAF, Material.SMALL_DRIPLEAF,
                    Material.PALE_MOSS_BLOCK, Material.BONE_BLOCK, Material.MAGMA_BLOCK,
                    Material.CARVED_PUMPKIN, Material.JACK_O_LANTERN,
                    // Coral (live coral drying out is a BlockFadeEvent — vetoed while tracked)
                    Material.TUBE_CORAL_BLOCK, Material.BRAIN_CORAL_BLOCK,
                    Material.BUBBLE_CORAL_BLOCK, Material.FIRE_CORAL_BLOCK,
                    Material.HORN_CORAL_BLOCK,
                    Material.TUBE_CORAL, Material.BRAIN_CORAL, Material.BUBBLE_CORAL,
                    Material.FIRE_CORAL, Material.HORN_CORAL,
                    Material.TUBE_CORAL_FAN, Material.BRAIN_CORAL_FAN, Material.BUBBLE_CORAL_FAN,
                    Material.FIRE_CORAL_FAN, Material.HORN_CORAL_FAN,
                    Material.DEAD_TUBE_CORAL_BLOCK, Material.DEAD_BRAIN_CORAL_BLOCK,
                    Material.DEAD_BUBBLE_CORAL_BLOCK, Material.DEAD_FIRE_CORAL_BLOCK,
                    Material.DEAD_HORN_CORAL_BLOCK,
                    Material.DEAD_TUBE_CORAL, Material.DEAD_BRAIN_CORAL, Material.DEAD_BUBBLE_CORAL,
                    Material.DEAD_FIRE_CORAL, Material.DEAD_HORN_CORAL,
                    Material.DEAD_TUBE_CORAL_FAN, Material.DEAD_BRAIN_CORAL_FAN,
                    Material.DEAD_BUBBLE_CORAL_FAN, Material.DEAD_FIRE_CORAL_FAN,
                    Material.DEAD_HORN_CORAL_FAN
            );
            case DECORATION -> listOf(
                    Material.STRAW_BED,
                    Material.LANTERN, Material.SOUL_LANTERN,
                    Material.COPPER_LANTERN, Material.EXPOSED_COPPER_LANTERN,
                    Material.WEATHERED_COPPER_LANTERN, Material.OXIDIZED_COPPER_LANTERN,
                    Material.WAXED_COPPER_LANTERN, Material.WAXED_EXPOSED_COPPER_LANTERN,
                    Material.WAXED_WEATHERED_COPPER_LANTERN, Material.WAXED_OXIDIZED_COPPER_LANTERN,
                    Material.LIGHTNING_ROD, Material.END_ROD,
                    Material.EXPOSED_LIGHTNING_ROD, Material.WEATHERED_LIGHTNING_ROD,
                    Material.OXIDIZED_LIGHTNING_ROD, Material.WAXED_LIGHTNING_ROD,
                    Material.WAXED_EXPOSED_LIGHTNING_ROD, Material.WAXED_WEATHERED_LIGHTNING_ROD,
                    Material.WAXED_OXIDIZED_LIGHTNING_ROD,
                    Material.CANDLE, Material.WHITE_CANDLE, Material.ORANGE_CANDLE,
                    Material.MAGENTA_CANDLE, Material.LIGHT_BLUE_CANDLE,
                    Material.YELLOW_CANDLE, Material.LIME_CANDLE,
                    Material.PINK_CANDLE, Material.GRAY_CANDLE,
                    Material.LIGHT_GRAY_CANDLE, Material.CYAN_CANDLE,
                    Material.PURPLE_CANDLE, Material.BLUE_CANDLE,
                    Material.BROWN_CANDLE, Material.GREEN_CANDLE,
                    Material.RED_CANDLE, Material.BLACK_CANDLE,
                    Material.FLOWER_POT,
                    Material.DANDELION, Material.GOLDEN_DANDELION,
                    Material.POPPY, Material.BLUE_ORCHID,
                    Material.ALLIUM, Material.AZURE_BLUET, Material.RED_TULIP,
                    Material.ORANGE_TULIP, Material.WHITE_TULIP, Material.PINK_TULIP,
                    Material.OXEYE_DAISY, Material.CORNFLOWER, Material.LILY_OF_THE_VALLEY,
                    Material.SUNFLOWER, Material.LILAC, Material.ROSE_BUSH, Material.PEONY,
                    Material.WITHER_ROSE, Material.TORCHFLOWER,
                    Material.PITCHER_PLANT, Material.PINK_PETALS, Material.WILDFLOWERS,
                    Material.CACTUS_FLOWER, Material.OPEN_EYEBLOSSOM, Material.CLOSED_EYEBLOSSOM,
                    Material.TORCH, Material.SOUL_TORCH, Material.COPPER_TORCH,
                    Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
                    Material.BELL, Material.AMETHYST_BLOCK,
                    Material.SMALL_AMETHYST_BUD, Material.MEDIUM_AMETHYST_BUD,
                    Material.LARGE_AMETHYST_BUD, Material.AMETHYST_CLUSTER,
                    Material.BOOKSHELF, Material.CHISELED_BOOKSHELF,
                    Material.LADDER, Material.SCAFFOLDING, Material.COBWEB,
                    Material.IRON_BARS, Material.IRON_CHAIN,
                    Material.COPPER_BARS, Material.EXPOSED_COPPER_BARS,
                    Material.WEATHERED_COPPER_BARS, Material.OXIDIZED_COPPER_BARS,
                    Material.WAXED_COPPER_BARS, Material.WAXED_EXPOSED_COPPER_BARS,
                    Material.WAXED_WEATHERED_COPPER_BARS, Material.WAXED_OXIDIZED_COPPER_BARS,
                    Material.COPPER_CHAIN, Material.EXPOSED_COPPER_CHAIN,
                    Material.WEATHERED_COPPER_CHAIN, Material.OXIDIZED_COPPER_CHAIN,
                    Material.WAXED_COPPER_CHAIN, Material.WAXED_EXPOSED_COPPER_CHAIN,
                    Material.WAXED_WEATHERED_COPPER_CHAIN, Material.WAXED_OXIDIZED_COPPER_CHAIN,
                    Material.GLOWSTONE, Material.SEA_LANTERN,
                    Material.HONEYCOMB_BLOCK, Material.DRIED_KELP_BLOCK,
                    Material.HANGING_ROOTS, Material.GLOW_LICHEN,
                    Material.PALE_HANGING_MOSS, Material.RESIN_CLUMP,
                    Material.VINE, Material.CAVE_VINES,
                    Material.TWISTING_VINES, Material.WEEPING_VINES,
                    Material.SKELETON_SKULL, Material.WITHER_SKELETON_SKULL,
                    Material.ZOMBIE_HEAD, Material.CREEPER_HEAD,
                    Material.DRAGON_HEAD, Material.PIGLIN_HEAD,
                    Material.PLAYER_HEAD,
                    Material.ARMOR_STAND,
                    Material.PAINTING,
                    Material.ITEM_FRAME, Material.GLOW_ITEM_FRAME,
                    Material.WHITE_BANNER, Material.ORANGE_BANNER,
                    Material.MAGENTA_BANNER, Material.LIGHT_BLUE_BANNER,
                    Material.YELLOW_BANNER, Material.LIME_BANNER,
                    Material.PINK_BANNER, Material.GRAY_BANNER,
                    Material.LIGHT_GRAY_BANNER, Material.CYAN_BANNER,
                    Material.PURPLE_BANNER, Material.BLUE_BANNER,
                    Material.BROWN_BANNER, Material.GREEN_BANNER,
                    Material.RED_BANNER, Material.BLACK_BANNER
            );
            case STAIRS_SLABS -> filterByNames("_STAIRS", "_SLAB");
            case FENCES_WALLS -> filterByNames("_FENCE", "_FENCE_GATE", "_WALL");
            case DOORS -> filterByNames("_DOOR", "_TRAPDOOR");
            case REDSTONE -> listOf(
                    Material.REDSTONE_BLOCK, Material.REDSTONE_LAMP,
                    Material.REDSTONE_TORCH, Material.REPEATER, Material.COMPARATOR,
                    Material.PISTON, Material.STICKY_PISTON,
                    Material.OBSERVER, Material.TARGET, Material.DAYLIGHT_DETECTOR,
                    Material.NOTE_BLOCK, Material.LEVER,
                    Material.STONE_BUTTON, Material.OAK_BUTTON, Material.SPRUCE_BUTTON,
                    Material.BIRCH_BUTTON, Material.JUNGLE_BUTTON, Material.ACACIA_BUTTON,
                    Material.DARK_OAK_BUTTON, Material.MANGROVE_BUTTON, Material.CHERRY_BUTTON,
                    Material.PALE_OAK_BUTTON, Material.POPLAR_BUTTON,
                    Material.BAMBOO_BUTTON, Material.CRIMSON_BUTTON, Material.WARPED_BUTTON,
                    Material.POLISHED_BLACKSTONE_BUTTON,
                    Material.STONE_PRESSURE_PLATE, Material.OAK_PRESSURE_PLATE,
                    Material.SPRUCE_PRESSURE_PLATE, Material.BIRCH_PRESSURE_PLATE,
                    Material.JUNGLE_PRESSURE_PLATE, Material.ACACIA_PRESSURE_PLATE,
                    Material.DARK_OAK_PRESSURE_PLATE, Material.MANGROVE_PRESSURE_PLATE,
                    Material.CHERRY_PRESSURE_PLATE, Material.BAMBOO_PRESSURE_PLATE,
                    Material.PALE_OAK_PRESSURE_PLATE, Material.POPLAR_PRESSURE_PLATE,
                    Material.CRIMSON_PRESSURE_PLATE, Material.WARPED_PRESSURE_PLATE,
                    Material.POLISHED_BLACKSTONE_PRESSURE_PLATE,
                    Material.LIGHT_WEIGHTED_PRESSURE_PLATE, Material.HEAVY_WEIGHTED_PRESSURE_PLATE,
                    Material.TRIPWIRE_HOOK,
                    // Rails: tracked rails can't be piston-moved, and popped supports go
                    // through the BlockDestroy two-phase untrack — no dupe path
                    Material.RAIL, Material.POWERED_RAIL,
                    Material.DETECTOR_RAIL, Material.ACTIVATOR_RAIL
            );
            case MISCELLANEOUS -> listOf(
                    Material.CRAFTING_TABLE, Material.LOOM, Material.CARTOGRAPHY_TABLE,
                    Material.SMITHING_TABLE, Material.FLETCHING_TABLE,
                    Material.GRINDSTONE, Material.STONECUTTER,
                    Material.COMPOSTER, Material.LECTERN, Material.CAULDRON,
                    Material.LODESTONE, Material.RESPAWN_ANCHOR,
                    Material.CRYING_OBSIDIAN, Material.OBSIDIAN,
                    Material.SPONGE, Material.WET_SPONGE,
                    Material.SLIME_BLOCK, Material.HONEY_BLOCK,
                    Material.BEE_NEST,
                    Material.CAKE, Material.DECORATED_POT,
                    Material.COPPER_BULB, Material.EXPOSED_COPPER_BULB,
                    Material.WEATHERED_COPPER_BULB, Material.OXIDIZED_COPPER_BULB,
                    Material.WAXED_COPPER_BULB, Material.WAXED_EXPOSED_COPPER_BULB,
                    Material.WAXED_WEATHERED_COPPER_BULB, Material.WAXED_OXIDIZED_COPPER_BULB,
                    Material.COPPER_GRATE, Material.EXPOSED_COPPER_GRATE,
                    Material.WEATHERED_COPPER_GRATE, Material.OXIDIZED_COPPER_GRATE,
                    Material.WAXED_COPPER_GRATE, Material.WAXED_EXPOSED_COPPER_GRATE,
                    Material.WAXED_WEATHERED_COPPER_GRATE, Material.WAXED_OXIDIZED_COPPER_GRATE,
                    Material.COPPER_DOOR, Material.EXPOSED_COPPER_DOOR,
                    Material.WEATHERED_COPPER_DOOR, Material.OXIDIZED_COPPER_DOOR,
                    Material.WAXED_COPPER_DOOR, Material.WAXED_EXPOSED_COPPER_DOOR,
                    Material.WAXED_WEATHERED_COPPER_DOOR, Material.WAXED_OXIDIZED_COPPER_DOOR,
                    Material.COPPER_TRAPDOOR, Material.EXPOSED_COPPER_TRAPDOOR,
                    Material.WEATHERED_COPPER_TRAPDOOR, Material.OXIDIZED_COPPER_TRAPDOOR,
                    Material.WAXED_COPPER_TRAPDOOR, Material.WAXED_EXPOSED_COPPER_TRAPDOOR,
                    Material.WAXED_WEATHERED_COPPER_TRAPDOOR, Material.WAXED_OXIDIZED_COPPER_TRAPDOOR,
                    Material.CUT_COPPER, Material.EXPOSED_CUT_COPPER,
                    Material.WEATHERED_CUT_COPPER, Material.OXIDIZED_CUT_COPPER,
                    Material.WAXED_CUT_COPPER, Material.WAXED_EXPOSED_CUT_COPPER,
                    Material.WAXED_WEATHERED_CUT_COPPER, Material.WAXED_OXIDIZED_CUT_COPPER,
                    Material.CHISELED_COPPER, Material.EXPOSED_CHISELED_COPPER,
                    Material.WEATHERED_CHISELED_COPPER, Material.OXIDIZED_CHISELED_COPPER,
                    Material.WAXED_CHISELED_COPPER, Material.WAXED_EXPOSED_CHISELED_COPPER,
                    Material.WAXED_WEATHERED_CHISELED_COPPER, Material.WAXED_OXIDIZED_CHISELED_COPPER
            );
        };
    }

    // ──────────────────────────────────────────────────────────────
    // Utility methods for building block lists
    // ──────────────────────────────────────────────────────────────

    /**
     * Filters all solid, block-type Materials whose name contains any of the given substrings.
     * Excludes anything in the EXCLUDED set.
     */
    private static List<Material> filterByNames(String... substrings) {
        return Arrays.stream(Material.values())
                // As a Paper plugin (paper-plugin.yml) this class skips Spigot's Commodore
                // bytecode rewrite, so Material.values() returns the RAW enum including the
                // 464 LEGACY_* constants — which pass isBlock()/isItem() and used to leak
                // into 7 categories by substring ("LEGACY_WOOL" contains "_WOOL").
                .filter(m -> !m.isLegacy())
                .filter(Material::isBlock)
                .filter(Material::isItem)    // Exclude block-only materials that can't be ItemStacks (wall signs, wall torches, etc.)
                .filter(m -> !EXCLUDED.contains(m))
                .filter(m -> {
                    String name = m.name();
                    for (String sub : substrings) {
                        if (name.contains(sub)) return true;
                    }
                    return false;
                })
                .sorted(Comparator.comparing(Material::name))
                .collect(Collectors.toList());
    }

    /**
     * Creates a list of the specified materials, filtering out any that are excluded.
     */
    private static List<Material> listOf(Material... materials) {
        List<Material> list = new ArrayList<>();
        for (Material m : materials) {
            if (!EXCLUDED.contains(m) && m.isBlock() && m.isItem()) {
                list.add(m);
            }
        }
        return list;
    }
}

