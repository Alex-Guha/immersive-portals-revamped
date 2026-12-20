/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.server.MinecraftServer;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals;

/**
 * The version of this API and which of Immersive Portals Revamped's ship features are on. Start here when another mod
 * depends on us optionally: check {@link #version()} for anything added after the release your mod requires.
 */
public final class IPRevampedAPI {
    /** This API's version; see {@link #version()}. */
    private static final int VERSION = 1;

    private IPRevampedAPI() {
    }

    /**
     * This API's version, raised by one whenever something is added to {@code iprevamped.api}. A method, not a
     * constant, so a mod compiled against an older jar still reads the version of the jar it runs with.
     * <ul>
     * <li>1: this class, {@link IPStraddleAPI}, {@link IPStraddleRenderAPI}, {@link PortalMap},
     * {@link IPShipPortalsAPI}, {@link IPPortalSettingsAPI}, {@link ShipUse}, {@link IPShipCrossingAPI},
     * {@link ShipPortalCheckEvent}, {@link IPPortalViewersAPI}, {@link IPPortalRayAPI}, {@link IPPortalAccessAPI},
     * {@link PortalAccessTarget}, {@link PortalAccessQueryEvent}, {@link PortalCrossingEvent},
     * {@link PortalCreationEvent}, {@link IPPortalRenderAPI}, {@link PortalViewEvent}, {@link IPPortalNeighbourAPI}, {@link IPPortalReachAPI}, {@link IPPortalLinkAPI} and {@link IPGlobalPortalsAPI}.</li>
     * </ul>
     */
    public static int version() {
        return VERSION;
    }

    /**
     * Whether ships straddle portals on {@code server}: they rest half through a portal, each half colliding with the
     * world it is in, and are handed to the destination once wholly through. When off (switched off, or another physics
     * backend runs the levels), ships cross portals in one step. False without Sable. Asks the server: a client of a
     * remote server cannot know. ({@code server} is not read yet: the setting is the same for every server in one game.)
     */
    public static boolean isStraddlingOn(final MinecraftServer server) {
        return SableCheck.LOADED && IPStraddle.isAvailable();
    }

    /**
     * Whether portals can be mounted on ships on {@code server} (a portal lit or placed on a ship moves with it). False
     * without Sable. Asks the server: a client of a remote server cannot know. ({@code server} is not read yet: the
     * setting is the same for every server in one game.)
     */
    public static boolean areShipPortalsOn(final MinecraftServer server) {
        return SableCheck.LOADED && IPShipPortals.isEnabled();
    }
}
