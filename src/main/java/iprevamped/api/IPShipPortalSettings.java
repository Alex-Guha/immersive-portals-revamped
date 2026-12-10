/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import qouteall.imm_ptl.core.compat.IPPortalShipSettings;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleAPIImpl;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.List;

/**
 * What a portal's own mod knows about ships at it. Each setting is kept in the portal's NBT, so it saves with the portal
 * and can also be set by command, for example {@code /portal set_portal_nbt
 * {immersive_portals_revamped:{ships:"refuse"}}} (keys {@code ships}, {@code rim}, {@code mountable}; values in lower
 * case). The setters change every loaded portal of the cluster; the face a ship goes through decides. Server side.
 */
public final class IPShipPortalSettings {
    private IPShipPortalSettings() {
    }

    public enum Ships {
        /** Ships straddle and cross the portal (the default). */
        ALLOW,
        /** Ships pass the portal's plane as if there were no portal. */
        IGNORE,
        /** Ships may rest half through, but cannot cross: they are pushed back, as a ship that does not fit on the far side is. */
        REFUSE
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

    public static void setShips(final Portal portal, final Ships ships) {
        IPPortalShipSettings.setForCluster(portal, s -> new IPPortalShipSettings.Settings(
                IPPortalShipSettings.Ships.valueOf(ships.name()), s.rim(), s.mountable()));
    }

    public static Ships ships(final Portal portal) {
        return Ships.valueOf(IPPortalShipSettings.of(portal).ships().name());
    }

    public static void setRim(final Portal portal, final Rim rim) {
        IPPortalShipSettings.setForCluster(portal, s -> new IPPortalShipSettings.Settings(
                s.ships(), IPPortalShipSettings.Rim.valueOf(rim.name()), s.mountable()));
    }

    public static Rim rim(final Portal portal) {
        return Rim.valueOf(IPPortalShipSettings.of(portal).rim().name());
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

    /**
     * @return the ships part way through {@code portal} or its flipped twin now (including those waiting there for ships
     * tied to them), and with {@code asExit} also those whose far half is at this end, through the portals leading back
     * here. A mod can check this before closing a portal, if it wants to wait. Server only; empty without straddling.
     */
    public static List<ServerSubLevel> shipsUsing(final Portal portal, final boolean asExit) {
        return IPStraddleAPIImpl.shipsUsing(portal, asExit);
    }
}
