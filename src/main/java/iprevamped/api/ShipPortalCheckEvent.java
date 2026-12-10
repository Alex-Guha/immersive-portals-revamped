/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.neoforged.bus.api.Event;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Whether a ship may use a portal, asked on the NeoForge bus each tick for each ship near a portal (straddling, and
 * crossing in one step). Listeners must be cheap and have no side effects. Server thread only; posted after our own rules
 * (and the portal's {@link IPShipPortalSettings}), so a listener can only make the answer stricter.
 */
public final class ShipPortalCheckEvent extends Event {
    public enum Decision {
        /** The ship may straddle and cross the portal. */
        ALLOW,
        /** It may rest half through but cannot cross: it is pushed back, as a ship that does not fit on the far side is. */
        REFUSE,
        /** The portal does not exist for this ship: it passes the plane as if there were no portal. */
        IGNORE_PORTAL
    }

    private final ServerSubLevel ship;
    private final Portal portal;
    private Decision decision;

    /** Posted by Immersive Portals Revamped; mods only listen. */
    public ShipPortalCheckEvent(final ServerSubLevel ship, final Portal portal, final Decision initial) {
        this.ship = ship;
        this.portal = portal;
        this.decision = initial;
    }

    public ServerSubLevel ship() {
        return this.ship;
    }

    public Portal portal() {
        return this.portal;
    }

    public Decision decision() {
        return this.decision;
    }

    /** Asks for {@code decision}; the strictest asked for wins ({@code ALLOW} < {@code REFUSE} < {@code IGNORE_PORTAL}). */
    public void decide(final Decision decision) {
        if (decision.ordinal() > this.decision.ordinal()) {
            this.decision = decision;
        }
    }
}
