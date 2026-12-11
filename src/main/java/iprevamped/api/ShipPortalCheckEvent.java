/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.neoforged.bus.api.Event;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Whether a ship may use a portal, asked on the NeoForge bus each tick for each ship near a portal (straddling, and
 * crossing in one step) that our own rules let the ship use: not for a portal that does not exist for the ship already
 * (one that ignores ships, the ship's own portal, a player aboard kept out by an access rule, a held Create: Pocket Sized
 * build). It starts at the portal's own setting ({@link IPPortalSettingsAPI#ships}) and a listener can only make it
 * stricter. Listeners must be cheap and have no side effects. Server thread only.
 */
public final class ShipPortalCheckEvent extends Event {
    private final ServerSubLevel ship;
    private final Portal portal;
    private ShipUse decision;

    /** Posted by us; mods listen to it and never post it. */
    public ShipPortalCheckEvent(final ServerSubLevel ship, final Portal portal, final ShipUse initial) {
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

    /** The answer so far: the strictest asked for. */
    public ShipUse decision() {
        return this.decision;
    }

    /** Asks for {@code use}; the strictest asked for wins ({@link ShipUse#isStricterThan}). */
    public void decide(final ShipUse use) {
        if (use.isStricterThan(this.decision)) {
            this.decision = use;
        }
    }
}
