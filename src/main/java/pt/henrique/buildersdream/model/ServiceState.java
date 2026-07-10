package pt.henrique.buildersdream.model;

/**
 * Represents the state of a player's BuildersDream service.
 */
public enum ServiceState {

    /**
     * The service is running — timer is counting down, effects are applied.
     */
    ACTIVE,

    /**
     * The service is paused — timer is frozen, effects are removed.
     */
    PAUSED,

    /**
     * The service has expired — timer reached zero.
     */
    EXPIRED,

    /**
     * The service was manually cancelled by the player or an admin.
     */
    CANCELLED
}

