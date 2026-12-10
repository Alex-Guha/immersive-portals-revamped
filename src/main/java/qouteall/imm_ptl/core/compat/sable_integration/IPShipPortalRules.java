/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalAnchors;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * The one decision whether a ship may use a portal, shared by both crossings: straddling ({@code IPStraddleController})
 * and the one-step crossing ({@link IPShipPortalTraversalImpl}). Every rule about which ships go through which portals
 * belongs in {@link #decide}; each crossing then asks only whether it can carry the ship through that portal itself
 * ({@link #straddlingCarries}, {@link #oneStepCarries}), which is a limit of that crossing, not a rule.
 */
public final class IPShipPortalRules {
    /** Scales this close to 1 count as unscaled. */
    private static final double UNSCALED_EPSILON = 1.0E-4;

    public enum Decision {
        /** The ship may straddle the portal and cross it. */
        ALLOW,
        /** It may straddle the portal but not cross it: the crossing is refused and it is pushed back. */
        REFUSE,
        /** The portal does not exist for this ship: no session, and it passes the plane as in plain Sable. */
        IGNORE
    }

    private IPShipPortalRules() {
    }

    /**
     * Whether {@code ship} may use {@code portal}. A ship that {@link #ignoresEveryPortal ignores every portal} ignores
     * this one; otherwise the portal must {@link #takesShips take ships}, and a ship never goes through a portal it
     * carries itself, at either end (docs/lessons/ship-mounted-portals.md), and every player aboard must be let through
 * ({@link IPShipAccess}). A portal set to refuse ships refuses it; then
     * other mods are asked ({@code iprevamped.api.ShipPortalCheckEvent}), and can only make it stricter.
     */
    public static Decision decide(final ServerSubLevel ship, final Portal portal) {
        if (ignoresEveryPortal(ship) || !takesShips(portal) || IPShipPortalAnchors.isCarriedBy(portal, ship)) {
            return Decision.IGNORE;
        }
        // access rules: every player aboard must be let through, or the portal is not there for the ship
        if (IPShipAccess.refusedAboard(ship, portal)) {
            return Decision.IGNORE;
        }
        final iprevamped.api.ShipPortalCheckEvent event = new iprevamped.api.ShipPortalCheckEvent(ship, portal, refusesShips(portal)
                ? iprevamped.api.ShipPortalCheckEvent.Decision.REFUSE : iprevamped.api.ShipPortalCheckEvent.Decision.ALLOW);
        try {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(event);
        } catch (final RuntimeException e) {
            if (!checkThrew) {
                checkThrew = true;
                org.slf4j.LoggerFactory.getLogger(IPShipPortalRules.class).error(
                        "[IPShipPortal] a mod's ShipPortalCheckEvent listener threw (logged once); the portal is used as our rules say", e);
            }
        }
        return switch (event.decision()) {
            case ALLOW -> Decision.ALLOW;
            case REFUSE -> Decision.REFUSE;
            case IGNORE_PORTAL -> Decision.IGNORE;
        };
    }

    private static boolean checkThrew;

    /**
     * The ships no portal exists for: Pym's held builds. A worn Pocket hat's body is pinned under the world (it follows
     * its wearer's head, and Pocket takes it along when the wearer changes dimension), and a detached build has none.
     * Sable Player Ragdoll's ragdolls are not among them: they straddle and are handed off as a jointed group
     * ({@link IPShipRagdollGuard}), and only the one-step crossing, which moves ships one by one, leaves them out.
     */
    public static boolean ignoresEveryPortal(final ServerSubLevel ship) {
        return IPPymCompat.isHeldBuild(ship);
    }

    /**
     * What the portal is, whatever the ship: teleportable, with a destination, flat (a box-shaped portal is not), not
     * meant for one player only, not set to be ignored by ships (its mod's or a command's setting), and unscaled, or scaled with Pym there to
     * resize the ship (docs/lessons/scaled-ships.md); the headless switch {@link IPStraddle#SCALED_IMAGES_TEST} opens
     * scaled portals to straddling without Pym.
     */
    public static boolean takesShips(final Portal portal) {
        return portal.isTeleportable() && portal.getDestDim() != null && portal.getPortalShape().isPlanar()
                && forEveryone(portal)
                && qouteall.imm_ptl.core.compat.IPPortalShipSettings.of(portal).ships() != qouteall.imm_ptl.core.compat.IPPortalShipSettings.Ships.IGNORE
                && (isUnscaled(portal) || IPPymCompat.isLoaded() || IPStraddle.SCALED_IMAGES_TEST);
    }

    /**
     * Whether a portal is not meant for one player only: IP's {@code specificPlayerId} lets a portal take that player
     * alone, and the nil UUID makes it one for everything but players ({@code Portal.canTeleportEntity}). Ships take
     * the second kind, and pass the first as if it were not there, as other entities do.
     */
    /**
     * Whether ships may rest half through {@code portal} but not cross it (its mod's or a command's setting): the
     * crossing is refused and the ship pushed back, as for a ship that does not fit on the far side.
     */
    public static boolean refusesShips(final Portal portal) {
        return qouteall.imm_ptl.core.compat.IPPortalShipSettings.of(portal).ships() == qouteall.imm_ptl.core.compat.IPPortalShipSettings.Ships.REFUSE;
    }

    private static boolean forEveryone(final Portal portal) {
        return portal.specificPlayerId == null || net.minecraft.Util.NIL_UUID.equals(portal.specificPlayerId);
    }

    /**
     * Whether straddling carries ships through {@code portal}, one that {@link #takesShips takes ships}: unscaled ones,
     * and scaled ones that resize what goes through ({@link IPStraddle#straddlesScaledPortal}). A scaled portal that
     * keeps sizes is crossed in one step.
     */
    public static boolean straddlingCarries(final Portal portal) {
        return isUnscaled(portal) || IPStraddle.straddlesScaledPortal(portal);
    }

    /**
     * Whether the one-step crossing carries ships through {@code portal}, one that {@link #takesShips takes ships}: not
     * through a ship-mounted portal (only straddling follows a moving portal), and not through a scaled one without Pym,
     * which it could not resize the ship for.
     */
    public static boolean oneStepCarries(final Portal portal) {
        return !IPShipPortalAnchors.isShipMounted(portal) && (isUnscaled(portal) || IPPymCompat.isLoaded());
    }

    public static boolean isUnscaled(final Portal portal) {
        return Math.abs(portal.getScale() - 1.0) <= UNSCALED_EPSILON;
    }
}
