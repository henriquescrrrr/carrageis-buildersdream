package pt.henrique.buildersdream.model;

import java.util.UUID;

/**
 * Represents an active (or paused) BuildersDream service for a specific player.
 * <p>
 * The timer tracks remaining time in milliseconds. When the service is ACTIVE,
 * elapsed time since {@link #lastResumedAt} is subtracted from {@link #remainingMs}
 * to get the effective remaining time.
 */
public class PlayerService {

    private final UUID playerUuid;
    private ServiceTier tier;
    private ServiceState state;
    private long remainingMs;
    private int pausesUsed;
    private final long startedAt;
    private long lastResumedAt;

    /**
     * Creates a new PlayerService.
     *
     * @param playerUuid    the UUID of the player who owns this service
     * @param tier          the service tier (CREATIVE or FLY_ONLY)
     * @param state         the initial state
     * @param remainingMs   remaining time in milliseconds
     * @param pausesUsed    number of manual pauses already used
     * @param startedAt     timestamp when the service was originally purchased
     * @param lastResumedAt timestamp when the timer last started counting
     */
    public PlayerService(UUID playerUuid, ServiceTier tier, ServiceState state,
                         long remainingMs, int pausesUsed, long startedAt, long lastResumedAt) {
        this.playerUuid = playerUuid;
        this.tier = tier;
        this.state = state;
        this.remainingMs = remainingMs;
        this.pausesUsed = pausesUsed;
        this.startedAt = startedAt;
        this.lastResumedAt = lastResumedAt;
    }

    // ──────────────────────────────────────────────────────────────
    // Getters
    // ──────────────────────────────────────────────────────────────

    public UUID getPlayerUuid() {
        return playerUuid;
    }

    public ServiceTier getTier() {
        return tier;
    }

    public ServiceState getState() {
        return state;
    }

    public long getRemainingMs() {
        return remainingMs;
    }

    public int getPausesUsed() {
        return pausesUsed;
    }

    public long getStartedAt() {
        return startedAt;
    }

    public long getLastResumedAt() {
        return lastResumedAt;
    }

    // ──────────────────────────────────────────────────────────────
    // Setters
    // ──────────────────────────────────────────────────────────────

    public void setState(ServiceState state) {
        this.state = state;
    }

    public void setRemainingMs(long remainingMs) {
        this.remainingMs = remainingMs;
    }

    public void setPausesUsed(int pausesUsed) {
        this.pausesUsed = pausesUsed;
    }

    public void setLastResumedAt(long lastResumedAt) {
        this.lastResumedAt = lastResumedAt;
    }

    // ──────────────────────────────────────────────────────────────
    // Calculated helpers
    // ──────────────────────────────────────────────────────────────

    /**
     * Calculates the effective remaining time in milliseconds.
     * If the service is ACTIVE, subtracts elapsed time since last resume.
     * If PAUSED, returns the stored remaining time as-is.
     *
     * @return remaining time in ms, clamped to 0 minimum
     */
    public long getEffectiveRemainingMs() {
        // The timer only counts down while ACTIVE *and* actually running.
        // lastResumedAt == 0 is the "frozen" sentinel set by snapshotRemaining()
        // (offline auto-pause on quit, and on shutdown before persisting). In that
        // case the stored remainingMs is already the up-to-date value, so return it
        // as-is. Without this guard, a freshly loaded/just-disconnected ACTIVE service
        // computes elapsed = now - 0 (~decades), clamps to 0, and is wrongly expired.
        if (state == ServiceState.PAUSED || lastResumedAt <= 0) {
            return remainingMs;
        }
        long elapsed = System.currentTimeMillis() - lastResumedAt;
        return Math.max(0, remainingMs - elapsed);
    }

    /**
     * @return true if the effective remaining time has reached zero
     */
    public boolean isExpired() {
        return getEffectiveRemainingMs() <= 0;
    }

    /**
     * Returns a human-readable formatted string of the remaining time.
     * Examples: "2h 45m", "12m 30s", "5s"
     *
     * @return formatted remaining time
     */
    public String getRemainingFormatted() {
        long ms = getEffectiveRemainingMs();
        long hours = ms / (1000L * 60 * 60);
        long minutes = (ms / (1000L * 60)) % 60;
        long seconds = (ms / 1000L) % 60;

        if (hours > 0) {
            return hours + "h " + minutes + "m";
        }
        if (minutes > 0) {
            return minutes + "m " + seconds + "s";
        }
        return seconds + "s";
    }

    /**
     * Pauses the service — snapshots the current remaining time and freezes the timer.
     * Increments the pause counter.
     */
    public void pause() {
        if (state != ServiceState.ACTIVE) return;
        // Snapshot remaining time before pausing
        long elapsed = System.currentTimeMillis() - lastResumedAt;
        this.remainingMs = Math.max(0, remainingMs - elapsed);
        this.state = ServiceState.PAUSED;
        this.lastResumedAt = 0;
        this.pausesUsed++;
    }

    /**
     * Resumes the service — sets lastResumedAt to now and switches to ACTIVE.
     */
    public void resume() {
        if (state != ServiceState.PAUSED) return;
        this.lastResumedAt = System.currentTimeMillis();
        this.state = ServiceState.ACTIVE;
    }

    /**
     * Snapshots the remaining time without changing state.
     * Used when a player disconnects to freeze the timer without using a pause slot.
     */
    public void snapshotRemaining() {
        if (state == ServiceState.ACTIVE && lastResumedAt > 0) {
            long elapsed = System.currentTimeMillis() - lastResumedAt;
            this.remainingMs = Math.max(0, remainingMs - elapsed);
            this.lastResumedAt = 0;
        }
    }
}

