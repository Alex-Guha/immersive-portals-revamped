/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import qouteall.imm_ptl.core.compat.IPPortalShipSettings;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Settings a portal's own mod gives a portal. Each is kept in the portal's NBT, so it saves with the portal and can also
 * be set by command, for example {@code /portal set_portal_nbt {immersive_portals_revamped:{ships:"refuse"}}} (keys
 * {@code ships}, {@code rim}, {@code mountable}; values in lower case). The setters change every loaded portal of the
 * cluster; the face a ship goes through decides. Server side: on a client they change nothing that lasts, as the server
 * sends the portal's NBT again.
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
        IPPortalShipSettings.setForCluster(portal, s -> new IPPortalShipSettings.Settings(ships, s.rim(), s.mountable()));
    }

    public static ShipUse ships(final Portal portal) {
        return IPPortalShipSettings.of(portal).ships();
    }

    public static void setRim(final Portal portal, final Rim rim) {
        IPPortalShipSettings.setForCluster(portal, s -> new IPPortalShipSettings.Settings(s.ships(), rim, s.mountable()));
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
        IPPortalShipSettings.setForCluster(portal, s -> new IPPortalShipSettings.Settings(s.ships(), s.rim(), mountable));
    }

    public static boolean isMountable(final Portal portal) {
        return IPPortalShipSettings.of(portal).mountable();
    }
}
