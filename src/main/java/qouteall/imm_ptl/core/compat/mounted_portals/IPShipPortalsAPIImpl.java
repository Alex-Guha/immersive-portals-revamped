/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mounted_portals;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import iprevamped.api.IPShipPortalsAPI;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPModListeners;
import qouteall.imm_ptl.core.compat.sable_integration.IPPymCompat;
import qouteall.imm_ptl.core.compat.sable_straddle.IPShipScale;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.animation.DeltaUnilateralPortalState;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.portal.nether_portal.BreakablePortalEntity;
import qouteall.q_misc_util.my_util.DQuaternion;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The implementation of {@code iprevamped.api.IPShipPortalsAPI} (no promise: only the API class is one). A portal
 * mounted here is mounted as a portal on assembled blocks or by {@code /immersive_portals_revamped shipportals mount}
 * is: its cluster's holder gets an {@link IPShipPortalDriver} and is a holder of {@link IPShipPortalAnchors}, so every
 * check of ours ({@code isShipMounted}, {@code isCarriedBy}, straddling, rendering, one-step crossings, shattering)
 * answers for it.
 */
public final class IPShipPortalsAPIImpl {
    /** How close [blocks, squared] a mount's plot position must be to count as the same. */
    private static final double SAME_POSE_DISTANCE_SQ = 1.0e-10;
    /** How close [blocks] a mount's plot size must be to count as the same. */
    private static final double SAME_SIZE = 1.0e-6;

    private static final List<IPShipPortalsAPI.ShatterListener> SHATTER_LISTENERS = new CopyOnWriteArrayList<>();
    /** Listeners that threw once: logged once each, then still called. */
    private static final Set<IPShipPortalsAPI.ShatterListener> THREW = new HashSet<>();

    private IPShipPortalsAPIImpl() {
    }

    /**
     * Mounts one end of {@code portal}'s cluster on {@code carrier}: the end {@code portal} is on ({@code nearEnd}) or the
     * end it leads to. {@code plotPos} and {@code plotOrientation} are that end's centre and orientation in the
     * carrier's plot (IP's orientation: the portal faces positive Z in its local frame).
     *
     * @return null when mounted, else why not
     */
    @Nullable
    public static String mount(final Portal portal, final boolean nearEnd, final ServerSubLevel carrier, final Vec3 plotPos,
                               final DQuaternion plotOrientation) {
        if (portal.level().isClientSide()) {
            return "portals are mounted on the server";
        }
        if (!IPShipPortals.isEnabled()) {
            return "ship-mounted portals are switched off";
        }
        if (portal instanceof BreakablePortalEntity) {
            return "a portal with a frame of blocks goes onto a ship with its frame, when the ship is assembled";
        }
        if (portal.getIsGlobal()) {
            return "a global portal cannot ride a ship";
        }
        if (portal.isRemoved()) {
            return "the portal is removed";
        }
        if (carrier.isRemoved()) {
            return "the ship is removed";
        }
        if (IPPymCompat.isHeldBuild(carrier)) {
            return "a held Create: Pocket Sized build carries no portals";
        }
        final Portal existing = portal.getAnimationHolder();
        final Portal holder = existing != null ? existing : portal;
        final boolean holderSide = IPShipPortalAnchors.isHolderSide(portal, holder);
        final boolean thisSide = nearEnd == holderSide;
        final UnilateralPortalState world = thisSide ? holder.getThisSideState() : holder.getOtherSideState();
        if (carrier.getLevel().dimension() != world.dimension()) {
            return "the ship is in " + carrier.getLevel().dimension().location() + ", that end of the portal in "
                    + world.dimension().location();
        }
        final double scale = IPShipScale.of(carrier.logicalPose());
        final UnilateralPortalState plot = new UnilateralPortalState(world.dimension(), plotPos, plotOrientation,
                world.width() / scale, world.height() / scale, world.thickness() / scale);
        if (alreadyMounted(holder, thisSide, carrier.getUniqueId(), plot)) {
            // mounting again where it is would rebuild the driver, reset the portal and resync it to every client
            return null;
        }
        IPShipPortalAnchors.attach(holder, thisSide, carrier.getUniqueId(), plot, DeltaUnilateralPortalState.fromDiff(plot, world));
        return null;
    }

    /** Whether that side of {@code holder} already rides {@code carrierId} at {@code plot} (its reference state). */
    private static boolean alreadyMounted(final Portal holder, final boolean thisSide, final UUID carrierId,
                                          final UnilateralPortalState plot) {
        final IPShipPortalDriver driver = IPShipPortalAnchors.driverOf(holder, thisSide);
        final UnilateralPortalState current = thisSide ? holder.animation.thisSideReferenceState
                : holder.animation.otherSideReferenceState;
        return driver != null && current != null && driver.carrier.equals(carrierId)
                && current.position().distanceToSqr(plot.position()) < SAME_POSE_DISTANCE_SQ
                && DQuaternion.isClose(current.orientation(), plot.orientation())
                && Math.abs(current.width() - plot.width()) < SAME_SIZE
                && Math.abs(current.height() - plot.height()) < SAME_SIZE;
    }

    /** @return where {@code portal}'s near end ({@code nearEnd}) or far end is mounted, or null */
    @Nullable
    public static IPShipPortalsAPI.Mount mountOf(final Portal portal, final boolean nearEnd) {
        final Portal existing = portal.getAnimationHolder();
        final Portal holder = existing != null ? existing : portal;
        final boolean thisSide = nearEnd == IPShipPortalAnchors.isHolderSide(portal, holder);
        final IPShipPortalDriver driver = IPShipPortalAnchors.driverOf(holder, thisSide);
        final UnilateralPortalState plot = thisSide ? holder.animation.thisSideReferenceState
                : holder.animation.otherSideReferenceState;
        return driver == null || plot == null ? null : new IPShipPortalsAPI.Mount(driver.carrier, plot.position(), plot.orientation());
    }

    /** Takes both ends of {@code portal}'s cluster off their ships, leaving them where they are. @return null, or why not */
    @Nullable
    public static String unmount(final Portal portal) {
        return IPShipPortalAnchors.unmountCustom(portal, "unmounted by a mod");
    }

    /** @return the ship carrying the end of {@code portal}'s cluster that {@code portal} is on ({@code nearEnd}) or its far end, or null */
    @Nullable
    public static UUID carrierOf(final Portal portal, final boolean nearEnd) {
        return nearEnd ? IPShipPortals.ownSideCarrier(portal) : IPShipPortals.farSideCarrier(portal);
    }

    public static void addShatterListener(final IPShipPortalsAPI.ShatterListener listener) {
        SHATTER_LISTENERS.add(listener);
    }

    /** Tells the listeners that the cluster of {@code portal}, mounted on a ship, is shattered for {@code reason}. */
    static void fireShattered(final Portal portal, final String reason) {
        IPModListeners.callEach(SHATTER_LISTENERS, THREW, "listener for shattered ship portals",
                listener -> listener.shattered(portal, reason));
    }
}
