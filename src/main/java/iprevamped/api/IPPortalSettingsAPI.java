/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import qouteall.imm_ptl.core.compat.IPPortalShipSettings;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Settings a portal's own mod gives a portal. Each is kept in the portal's NBT, so it saves with the portal and can also
 * be set by command, for example {@code /portal set_portal_nbt {immersive_portals_revamped:{ships:"refuse"}}} (keys
 * {@code ships}, {@code rim}, {@code mountable}, values in lower case; {@code drawRange}, a number of blocks). The ship
 * settings' setters change every loaded portal of the cluster, and the face a ship goes through decides;
 * {@link #setDrawRange} changes only the portal given. Server side: on a client they change nothing that lasts, as the
 * server sends the portal's NBT again.
 */
public final class IPPortalSettingsAPI {
    private IPPortalSettingsAPI() {
    }

    /** The invisible frame a portal standing in open air gets, so ships rest half through it instead of sliding out. */
    public enum Rim {
        /** A frame when the portal stands in open air, none when it is set into terrain or framed by blocks (the default). */
        AUTO,
        /** A frame wherever the portal is (still none around a portal that is not a rectangle). */
        ALWAYS,
        /** Never a frame. */
        NEVER
    }

    /** What ships may do at the portal ({@link ShipUse#ALLOW} by default). */
    public static void setShips(final Portal portal, final ShipUse ships) {
        IPPortalShipSettings.setForCluster(portal, s -> s.withShips(ships));
    }

    public static ShipUse ships(final Portal portal) {
        return IPPortalShipSettings.of(portal).ships();
    }

    public static void setRim(final Portal portal, final Rim rim) {
        IPPortalShipSettings.setForCluster(portal, s -> s.withRim(rim));
    }

    public static Rim rim(final Portal portal) {
        return IPPortalShipSettings.of(portal).rim();
    }

    /**
     * False keeps the portal off ships when the blocks it rests on are assembled into one (true by default, for portals
     * of Immersive Portals' own entity type; portals of a mod's own type are never mounted that way). Mounting it on
     * purpose ({@link IPShipPortalsAPI#mount}) still works.
     */
    public static void setMountable(final Portal portal, final boolean mountable) {
        IPPortalShipSettings.setForCluster(portal, s -> s.withMountable(mountable));
    }

    public static boolean isMountable(final Portal portal) {
        return IPPortalShipSettings.of(portal).mountable();
    }

    /**
     * Draws {@code portal}'s view only within {@code blocks} of the camera, fading out over the last quarter as at any
     * draw limit; past it the portal shows nothing of its far side, where a mod can draw a LOD of its own
     * ({@link IPPortalRenderAPI#visibility}). A player's own limit (the render distance, the portal draw distance option)
     * still applies when it is shorter. Only this portal, not the rest of its cluster (each face is seen from its own
     * side); portals made from it by command copy it. 0 or less: no limit of its own (the default).
     */
    public static void setDrawRange(final Portal portal, final double blocks) {
        IPPortalShipSettings.set(portal, s -> s.withDrawRange(blocks));
    }

    /** @return {@code portal}'s own draw range [blocks], 0 when it has none; what applies on a client: {@link IPPortalRenderAPI#drawRange} */
    public static double drawRangeOf(final Portal portal) {
        return IPPortalShipSettings.of(portal).drawRange();
    }
}
