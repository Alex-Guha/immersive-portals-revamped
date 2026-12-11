/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

/**
 * What a ship may do at a portal: a portal's own setting ({@link IPPortalSettingsAPI#setShips}) and other mods' answers
 * ({@link ShipPortalCheckEvent}). Where several answers are given, the strictest wins.
 */
public enum ShipUse {
    /** Ships straddle the portal and cross it (the default). */
    ALLOW(0),
    /**
     * Ships may rest half through the portal but cannot cross it: they are pushed back, as a ship that does not fit on the
     * far side is.
     */
    REFUSE(1),
    /** The portal does not exist for ships: they pass its plane as if there were no portal. */
    IGNORE(2);

    private final int strictness;

    ShipUse(final int strictness) {
        this.strictness = strictness;
    }

    /** Whether this answer is stricter than {@code other} ({@code ALLOW}, then {@code REFUSE}, then {@code IGNORE}). */
    public boolean isStricterThan(final ShipUse other) {
        return this.strictness > other.strictness;
    }
}
