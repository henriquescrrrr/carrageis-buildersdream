package pt.henrique.buildersdream.storage;

import pt.henrique.buildersdream.config.ConfigManager;
import pt.henrique.buildersdream.model.PlayerService;
import pt.henrique.buildersdream.model.ServiceState;
import pt.henrique.buildersdream.model.ServiceTier;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite database manager for BuildersDream.
 * <p>
 * Manages two tables:
 * <ul>
 *   <li><b>dream_services</b> — active/paused/historical player services</li>
 *   <li><b>dream_blocks</b> — blocks placed during a BuildersDream service</li>
 * </ul>
 * All write operations are async. Read operations during startup are synchronous
 * to ensure data is available before the plugin finishes enabling.
 */
public class DatabaseManager {

    private final Logger logger;
    private Connection connection;
    private final File dbFile;

    /**
     * All async writes run on this single-thread executor rather than the common
     * ForkJoinPool. A SQLite {@link Connection} is not safe for concurrent statement
     * execution, and serializing writes here also preserves ordering (e.g. a block's
     * track-then-untrack) and lets {@link #close()} flush every queued write before the
     * connection is closed — otherwise a shutdown could race and silently drop writes.
     */
    private final ExecutorService dbExecutor =
            Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "BuildersDream-DB");
                t.setDaemon(true);
                return t;
            });

    /**
     * Creates the DatabaseManager and initializes the SQLite connection + tables.
     *
     * @param dataFolder the plugin's data folder
     * @param config     the config manager
     */
    public DatabaseManager(File dataFolder, ConfigManager config) {
        this.logger = Logger.getLogger("BuildersDream");
        this.dbFile = new File(dataFolder, config.getDatabaseFile());

        // Ensure data folder exists
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }

        connect();
        createTables();
    }

    // ──────────────────────────────────────────────────────────────
    // Connection management
    // ──────────────────────────────────────────────────────────────

    /**
     * Opens the SQLite connection.
     */
    private void connect() {
        try {
            connection = DriverManager.getConnection("jdbc:sqlite:" + dbFile.getAbsolutePath());
            // Enable WAL mode for better concurrent read/write performance
            try (Statement stmt = connection.createStatement()) {
                stmt.execute("PRAGMA journal_mode=WAL");
                stmt.execute("PRAGMA busy_timeout=5000");
            }
            logger.info("[Database] Connected to SQLite: " + dbFile.getName());
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "[Database] Failed to connect to SQLite!", e);
        }
    }

    /**
     * Creates the required tables if they don't exist.
     */
    private void createTables() {
        try (Statement stmt = connection.createStatement()) {
            // Services table
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS dream_services (
                    uuid            TEXT PRIMARY KEY,
                    tier            TEXT NOT NULL,
                    state           TEXT NOT NULL,
                    remaining_ms    BIGINT NOT NULL,
                    pauses_used     INT NOT NULL DEFAULT 0,
                    started_at      BIGINT NOT NULL,
                    last_resumed_at BIGINT,
                    expires_at      BIGINT
                )
            """);

            // Blocks table
            stmt.execute("""
                CREATE TABLE IF NOT EXISTS dream_blocks (
                    world       TEXT    NOT NULL,
                    x           INT     NOT NULL,
                    y           INT     NOT NULL,
                    z           INT     NOT NULL,
                    builder     TEXT    NOT NULL,
                    placed_at   BIGINT  NOT NULL,
                    PRIMARY KEY (world, x, y, z)
                )
            """);

            // Index for fast position lookups
            stmt.execute("""
                CREATE INDEX IF NOT EXISTS idx_dream_blocks_pos 
                ON dream_blocks(world, x, y, z)
            """);

            logger.info("[Database] Tables initialized.");
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "[Database] Failed to create tables!", e);
        }
    }

    /**
     * Closes the database connection. Call on plugin disable.
     */
    public void close() {
        // Stop accepting new writes and let every queued write finish before we close the
        // connection, so a shutdown never drops a pending service save or block-track write.
        dbExecutor.shutdown();
        try {
            if (!dbExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                logger.warning("[Database] Timed out flushing pending writes; some may be lost.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (connection != null && !connection.isClosed()) {
                connection.close();
                logger.info("[Database] Connection closed.");
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING, "[Database] Error closing connection.", e);
        }
    }

    // ──────────────────────────────────────────────────────────────
    // Service operations
    // ──────────────────────────────────────────────────────────────

    /**
     * Loads all active or paused services from the database (synchronous — used at startup).
     *
     * @return a map of UUID → PlayerService
     */
    public Map<UUID, PlayerService> loadActiveServices() {
        Map<UUID, PlayerService> services = new HashMap<>();
        String sql = "SELECT * FROM dream_services WHERE state IN ('ACTIVE', 'PAUSED')";

        try (PreparedStatement stmt = connection.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                UUID uuid = UUID.fromString(rs.getString("uuid"));
                ServiceTier tier = ServiceTier.valueOf(rs.getString("tier"));
                ServiceState state = ServiceState.valueOf(rs.getString("state"));
                long remainingMs = rs.getLong("remaining_ms");
                int pausesUsed = rs.getInt("pauses_used");
                long startedAt = rs.getLong("started_at");
                long lastResumedAt = rs.getLong("last_resumed_at");

                PlayerService service = new PlayerService(uuid, tier, state,
                        remainingMs, pausesUsed, startedAt, lastResumedAt);
                services.put(uuid, service);
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "[Database] Failed to load active services!", e);
        }

        return services;
    }

    /**
     * Saves a player service to the database (async).
     * Uses INSERT OR REPLACE to handle both new and updated services.
     *
     * @param service the service to save
     * @return a CompletableFuture that completes when the save is done
     */
    public CompletableFuture<Void> saveService(PlayerService service) {
        return CompletableFuture.runAsync(() -> {
            String sql = """
                INSERT OR REPLACE INTO dream_services 
                    (uuid, tier, state, remaining_ms, pauses_used, started_at, last_resumed_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """;

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                stmt.setString(1, service.getPlayerUuid().toString());
                stmt.setString(2, service.getTier().name());
                stmt.setString(3, service.getState().name());
                stmt.setLong(4, service.getRemainingMs());
                stmt.setInt(5, service.getPausesUsed());
                stmt.setLong(6, service.getStartedAt());
                stmt.setLong(7, service.getLastResumedAt());
                // Calculate expires_at for reference
                long expiresAt = service.getState() == ServiceState.ACTIVE
                        ? service.getLastResumedAt() + service.getRemainingMs()
                        : 0;
                stmt.setLong(8, expiresAt);
                stmt.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "[Database] Failed to save service for " + service.getPlayerUuid(), e);
            }
        }, dbExecutor);
    }

    /**
     * Deletes a player's service from the database (async).
     *
     * @param uuid the player's UUID
     * @return a CompletableFuture that completes when the deletion is done
     */
    public CompletableFuture<Void> deleteService(UUID uuid) {
        return CompletableFuture.runAsync(() -> {
            String sql = "DELETE FROM dream_services WHERE uuid = ?";
            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                stmt.setString(1, uuid.toString());
                stmt.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "[Database] Failed to delete service for " + uuid, e);
            }
        }, dbExecutor);
    }

    // ──────────────────────────────────────────────────────────────
    // Block tracking operations
    // ──────────────────────────────────────────────────────────────

    /**
     * Loads all tracked block positions from the database (synchronous — used at startup).
     *
     * @return a set of "world:x:y:z" string keys
     */
    public Set<String> loadAllBlockPositions() {
        Set<String> positions = new HashSet<>();
        String sql = "SELECT world, x, y, z FROM dream_blocks";

        try (PreparedStatement stmt = connection.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            while (rs.next()) {
                String key = rs.getString("world") + ":" +
                        rs.getInt("x") + ":" +
                        rs.getInt("y") + ":" +
                        rs.getInt("z");
                positions.add(key);
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "[Database] Failed to load block positions!", e);
        }

        return positions;
    }

    /**
     * Tracks a placed block in the database (async).
     *
     * @param world   the world name
     * @param x       the X coordinate
     * @param y       the Y coordinate
     * @param z       the Z coordinate
     * @param builder the UUID of the player who placed the block
     * @return a CompletableFuture that completes when saved
     */
    public CompletableFuture<Void> trackBlock(String world, int x, int y, int z, UUID builder) {
        return CompletableFuture.runAsync(() -> {
            String sql = """
                INSERT OR REPLACE INTO dream_blocks (world, x, y, z, builder, placed_at)
                VALUES (?, ?, ?, ?, ?, ?)
            """;

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                stmt.setString(1, world);
                stmt.setInt(2, x);
                stmt.setInt(3, y);
                stmt.setInt(4, z);
                stmt.setString(5, builder.toString());
                stmt.setLong(6, System.currentTimeMillis());
                stmt.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "[Database] Failed to track block at " + world + ":" + x + "," + y + "," + z, e);
            }
        }, dbExecutor);
    }

    /**
     * Untracks a block from the database (async).
     *
     * @param world the world name
     * @param x     the X coordinate
     * @param y     the Y coordinate
     * @param z     the Z coordinate
     * @return a CompletableFuture that completes when deleted
     */
    public CompletableFuture<Void> untrackBlock(String world, int x, int y, int z) {
        return CompletableFuture.runAsync(() -> {
            String sql = "DELETE FROM dream_blocks WHERE world = ? AND x = ? AND y = ? AND z = ?";

            try (PreparedStatement stmt = connection.prepareStatement(sql)) {
                stmt.setString(1, world);
                stmt.setInt(2, x);
                stmt.setInt(3, y);
                stmt.setInt(4, z);
                stmt.executeUpdate();
            } catch (SQLException e) {
                logger.log(Level.SEVERE, "[Database] Failed to untrack block at " + world + ":" + x + "," + y + "," + z, e);
            }
        }, dbExecutor);
    }
}

