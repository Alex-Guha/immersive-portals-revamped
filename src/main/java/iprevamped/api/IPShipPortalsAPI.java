/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalsAPIImpl;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.UUID;

/**
 * Portals of a mod's own that ride on ships. A portal mounted here moves with its ship as a portal lit or drawn on a
 * ship's blocks does, and the rest of Immersive Portals Revamped treats it the same way: the ship carrying it never
 * goes through it, ships straddle it, it is drawn on the ship, and it is shattered when it can no longer follow its
 * ship. Whether ship-mounted portals are on at all: {@link IPRevampedAPI#areShipPortalsOn}.
 * <p>
 * A cluster has two ends: the portal and its flipped twin on one side, the reverse and parallel portals at its
 * destination. Each end rides at most one ship; the other may be fixed in the world, or ride another ship, or the same
 * one. Mount each end that rides a ship once, with its pose in the ship's plot (what a block on the ship knows, which
 * does not drift as the ship moves).
 * <p>
 * Reasons ({@link #mount}'s, {@link #unmount}'s, {@link ShatterListener}'s) are words for a log or a player, which may
 * change: don't branch on them. To know beforehand whether a mount can work, check {@link IPRevampedAPI#areShipPortalsOn}.
 */
public final class IPShipPortalsAPI {
    private IPShipPortalsAPI() {
    }

    /** One end of a portal's cluster, as seen from a portal of it. */
    public enum End {
        /** The end the portal is on (it and its flipped twin). */
        NEAR,
        /** The end the portal leads to (its reverse and parallel portals). */
        FAR
    }

    /**
     * Mounts {@code end} of {@code portal}'s cluster on {@code carrier}, from the next tick on. Server only; clients are
     * told with the portal. Mounting an end again moves it to the new ship or pose; mounting it again on the ship and at
     * the pose it already has ({@link #mountOf}) does nothing, so a mod may mount its portals each time it checks them.
     *
     * @param plotPos         the centre of that end in the carrier's plot
     * @param plotOrientation that end's orientation in the carrier's plot, in Immersive Portals' own type for portal
     *                        orientations (the portal faces positive Z in its local frame:
     *                        {@code PortalManipulation.getPortalOrientationQuaternion(axisW, axisH)})
     * @return null when mounted; otherwise why not, in words for a log or a player: ship-mounted portals are off, the
     * portal has a frame of blocks (those go onto ships with their frame when the ship is assembled), it is a global
     * portal, it or the ship is removed, the ship is a held Create: Pocket Sized build, or the ship is not in that end's
     * dimension
     */
    @Nullable
    public static String mount(final Portal portal, final End end, final ServerSubLevel carrier, final Vec3 plotPos,
                               final DQuaternion plotOrientation) {
        return IPShipPortalsAPIImpl.mount(portal, end == End.NEAR, carrier, plotPos, plotOrientation);
    }

    /**
     * Takes both ends of {@code portal}'s cluster off their ships; they stay where they are now. Server only.
     *
     * @return null when done, otherwise why not (it is not mounted, or it is a portal with a frame of blocks, which comes
     * off its ship when the ship is disassembled)
     */
    @Nullable
    public static String unmount(final Portal portal) {
        return SableCheck.LOADED ? IPShipPortalsAPIImpl.unmount(portal) : "it is not mounted (Sable is not installed)";
    }

    /**
     * @return the UUID of the ship carrying {@code end} of {@code portal}'s cluster, or null when it is fixed in the
     * world; server and client
     */
    @Nullable
    public static UUID carrierOf(final Portal portal, final End end) {
        return SableCheck.LOADED ? IPShipPortalsAPIImpl.carrierOf(portal, end == End.NEAR) : null;
    }

    /**
     * Where {@code end} of {@code portal}'s cluster is mounted: the ship and the pose in its plot that {@link #mount} was
     * given (mounting it again with these does nothing). A record mods read and never construct.
     *
     * @param carrier         the ship's UUID
     * @param plotPos         the centre of that end in the carrier's plot
     * @param plotOrientation that end's orientation in the carrier's plot, as {@link #mount} takes it
     */
    public record Mount(UUID carrier, Vec3 plotPos, DQuaternion plotOrientation) {
    }

    /**
     * @return where {@code end} of {@code portal}'s cluster is mounted, or null when it is fixed in the world; server
     * and client. A portal with a frame of blocks on an assembled ship answers too, with where its frame is on the ship
     */
    @Nullable
    public static Mount mountOf(final Portal portal, final End end) {
        return SableCheck.LOADED ? IPShipPortalsAPIImpl.mountOf(portal, end == End.NEAR) : null;
    }

    /**
     * @return whether either end of {@code portal}'s cluster rides a ship (then the portal moves, or leads somewhere that
     * moves); server and client. Which end, and which ship: {@link #carrierOf}
     */
    public static boolean isShipMounted(final Portal portal) {
        return IPShipPortals.isShipMounted(portal);
    }

    /** Told when a cluster mounted on a ship is shattered. */
    @FunctionalInterface
    public interface ShatterListener {
        /**
         * {@code portal}'s cluster, mounted on a ship, is being shattered: its ship was removed, went through a portal,
         * was not loaded for too long, was packed into a Create: Pocket Sized case, its link is under too much strain,
         * ship-mounted portals were switched off, or a part of a nether portal was destroyed. Called on the server before
         * the cluster's portals are removed (a portal of it whose ship is not loaded is made inert instead); when a part
         * was destroyed, {@code portal} is one that is left, if any is loaded. {@code reason} is in words, for a log.
         */
        void shattered(Portal portal, String reason);
    }

    /**
     * Adds a listener for every cluster mounted on a ship that is shattered, the mod's own and others'. One that throws
     * is logged once.
     */
    public static void addShatterListener(final ShatterListener listener) {
        if (SableCheck.LOADED) {
            IPShipPortalsAPIImpl.addShatterListener(listener);
        }
    }
}
