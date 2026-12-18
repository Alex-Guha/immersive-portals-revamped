/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mounted_portals;

import com.mojang.logging.LogUtils;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.compat.IPPortalShipSettings;
import qouteall.imm_ptl.core.compat.sable_integration.IPPymCompat;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalState;
import qouteall.imm_ptl.core.portal.animation.DeltaUnilateralPortalState;
import qouteall.imm_ptl.core.portal.animation.PortalAnimationDriver;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import qouteall.imm_ptl.core.portal.nether_portal.BreakablePortalEntity;

import java.util.UUID;

/**
 * Portals placed on a ship by the mod that makes them (docs/lessons/api/portal-mods.md, "Portals placed in a ship's
 * plot"): a portal gun aims with {@code Level.clip}, which Sable answers in the ship's plot coordinates, so the portal
 * it fires at a hull is made at plot coordinates, and its partner's destination is set to them. Either end of such a
 * portal found in a plot is mounted on that ship: when the portal is added to the level (before Sable's spawn kick would
 * move it out of the plot, position only), and when its mod resyncs it after changing it. An end its mod moves
 * elsewhere afterwards (fired again) is mounted there or, moved into the world, taken off its ship, instead of being
 * put back by the driver.
 * <p>
 * IP links a gun's two portals as a cluster (each is the other's reverse portal), so an end is mounted on the
 * cluster's holder, and an edit to a portal that is not the holder is first passed to the rest of the cluster
 * ({@code rectifyClusterPortals}), or the holder's next tick would put it back. Not for frame portals (mounted with
 * their frame), global portals, portals set not mountable, or portals with an animation of their own mod's.
 */
public final class IPShipPortalPlacement {
    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * How far [blocks, and for its unit axes] an end may be from where its driver last put it and still count as not
     * moved by its mod. Rounding alone reaches a few millionths: taking one end of a cluster off its ship (disassembled)
     * snaps the other end's axes to the world's by about 2.5E-6, and at 1E-6 that end, still on its own ship, was taken
     * off it too as moved by its mod. A mod's own moves start at a thousandth: Immersive Portal Gun sets a portal 0.001
     * off the wall it hits, and an end of it put back there by its mod must count as moved.
     */
    private static final double MOVED = 1.0E-4;

    /** Set while ends are placed, as placing them resyncs portals. */
    private static boolean placing;

    private IPShipPortalPlacement() {
    }

    /** A portal's own end, found in a ship's plot before it was added and moved to where that ship puts it. */
    public record Pending(ServerSubLevel ship) {
    }

    /**
     * Before {@code portal} is added to its level: when its own end is in a ship's plot, moves it to where the ship puts
     * that spot, so Sable's spawn kick leaves it alone.
     *
     * @return the ship to mount that end on once the portal is added, or null
     */
    @Nullable
    public static Pending beforeAdded(final Portal portal) {
        if (!placeable(portal)) {
            return null;
        }
        final ServerSubLevel ship = toWorld(portal, true);
        return ship == null ? null : new Pending(ship);
    }

    /** After {@code portal} was added ({@code added}): mounts the end {@code pending} names, and its far end if in a plot. */
    public static void afterAdded(final Portal portal, @Nullable final Pending pending, final boolean added) {
        if (!added || placing || !placeable(portal)) {
            return;
        }
        placing = true;
        try {
            place(portal, pending == null ? null : pending.ship(), toWorld(portal, false));
        } finally {
            placing = false;
        }
    }

    /**
     * Before {@code portal} is synced to clients ({@code Portal.reloadAndSyncToClient}, which a mod calls after changing
     * a portal): each end of it in a ship's plot is mounted there, and a mounted end its mod moved elsewhere is mounted
     * where it is now or left there.
     */
    public static void beforeSync(final Portal portal) {
        if (placing || !placeable(portal)) {
            return;
        }
        placing = true;
        try {
            final ServerSubLevel own = toWorld(portal, true);
            final ServerSubLevel far = toWorld(portal, false);
            place(portal, own, far);
        } finally {
            placing = false;
        }
    }

    /**
     * Moves {@code portal}'s end ({@code own}, else its far end) out of the plot it is in to where its ship puts it.
     *
     * @return that ship, or null when the end is not in a ship's plot
     */
    @Nullable
    private static ServerSubLevel toWorld(final Portal portal, final boolean own) {
        final UnilateralPortalState now = own ? portal.getThisSideState() : portal.getOtherSideState();
        final ServerLevel level = portal.getServer() == null ? null : portal.getServer().getLevel(now.dimension());
        final ServerSubLevel ship = level == null ? null : shipAt(level, now.position());
        if (ship == null) {
            return null;
        }
        final UnilateralPortalState world = IPShipPortalAnchors.fromPlot(now, ship.logicalPose());
        if (own) {
            portal.setThisSideState(world);
        } else {
            portal.setPortalState(UnilateralPortalState.combine(portal.getThisSideState(), world));
        }
        return ship;
    }

    /**
     * Mounts, moves or ends the mounts of {@code portal}'s cluster after its ends were moved out of plots: {@code own}
     * and {@code far} are the ships those ends are on now (null for an end in the world).
     */
    private static void place(final Portal portal, @Nullable final ServerSubLevel own, @Nullable final ServerSubLevel far) {
        final Portal existing = portal.getAnimationHolder();
        if ((own != null || far != null) && existing != null && existing != portal && IPShipPortalAnchors.isHolder(existing)) {
            // its mod put an end of this portal on a ship: the holder's next tick would move it back to agree with the
            // holder, so the rest of the cluster agrees with this portal instead (all in world coordinates by now). Only
            // then: a resync of a portal nobody changed would push its last-tick state onto the holder
            portal.rectifyClusterPortals(true);
        }
        final Portal holder = existing != null ? existing : portal;
        final boolean ownIsHolderSide = IPShipPortalAnchors.isHolderSide(portal, holder);
        placeEnd(portal, holder, ownIsHolderSide, own);
        placeEnd(portal, holder, !ownIsHolderSide, far);
    }

    /** One end of {@code holder}'s cluster ({@code thisSide}, else its far end), now on {@code ship} or in the world. */
    private static void placeEnd(final Portal portal, final Portal holder, final boolean thisSide,
                                 @Nullable final ServerSubLevel ship) {
        final UnilateralPortalState world = thisSide ? holder.getThisSideState() : holder.getOtherSideState();
        final IPShipPortalDriver driver = IPShipPortalAnchors.driverOf(holder, thisSide);
        if (ship != null) {
            final UnilateralPortalState plot = IPShipPortalAnchors.toPlot(world, ship.logicalPose());
            if (sameMount(holder, thisSide, driver, ship.getUniqueId(), plot)) {
                return;
            }
            if (IPShipPortalAnchors.carriesEnd(holder, ship.getUniqueId(), plot)) {
                // another portal of this end, not linked to it yet, already holds it there: IP links them next. The
                // mount this end had elsewhere (a gun's unpaired portal leads to a spot of its own) is let go first, or
                // the merge of the two holders kept that stale mount and dropped the other portal's
                if (driver != null) {
                    IPShipPortalAnchors.detach(holder, thisSide, world, null, "moved by its mod onto another portal's mount");
                }
                return;
            }
            IPShipPortalAnchors.attach(holder, thisSide, ship.getUniqueId(), plot, DeltaUnilateralPortalState.fromDiff(plot, world));
            LOGGER.info("[IPShipPortal] {}: {} placed on ship {} by its mod ({})", holder,
                    thisSide ? "its own end" : "its far end", ship.getUniqueId(), portal);
            return;
        }
        if (driver != null && (driver.dimension != world.dimension() || movedByItsMod(holder, thisSide, driver, world))) {
            IPShipPortalAnchors.detach(holder, thisSide, world, null, "moved off its ship by its mod");
        }
    }

    /** Whether that end already rides {@code shipId} at {@code plot}: its mod set it again to where it was. */
    private static boolean sameMount(final Portal holder, final boolean thisSide, @Nullable final IPShipPortalDriver driver,
                                     final UUID shipId, final UnilateralPortalState plot) {
        final UnilateralPortalState current = thisSide ? holder.animation.thisSideReferenceState
                : holder.animation.otherSideReferenceState;
        return driver != null && current != null && driver.carrier.equals(shipId) && IPShipPortalAnchors.samePlace(current, plot)
                && samePose(current, plot);
    }

    /**
     * Whether a mounted end is where neither its driver's last result nor its ship's present pose puts it: its mod moved
     * it. Both, as a resync can come between the ship's move and the holder's tick (the pose is newer than the state), or
     * right after the end was mounted again between ticks (the state is newer than the last result). Not before the
     * driver first placed the end: a mount at another spot than where the portal stands moves it there at the next tick.
     */
    private static boolean movedByItsMod(final Portal holder, final boolean thisSide, final IPShipPortalDriver driver,
                                         final UnilateralPortalState now) {
        if (!driver.placed()) {
            // mounted since the holder's last animation: the end is not where the driver will put it yet
            return false;
        }
        final PortalState animated = holder.animation.thisTickAnimatedState != null ? holder.animation.thisTickAnimatedState
                : holder.animation.lastTickAnimatedState;
        if (animated != null && samePose(now, thisSide ? UnilateralPortalState.extractThisSide(animated)
                : UnilateralPortalState.extractOtherSide(animated))) {
            return false;
        }
        final UnilateralPortalState plot = thisSide ? holder.animation.thisSideReferenceState
                : holder.animation.otherSideReferenceState;
        final ServerLevel level = holder.getServer() == null ? null : holder.getServer().getLevel(driver.dimension);
        final SubLevelContainer container = level == null ? null : SubLevelContainer.getContainer(level);
        final SubLevel ship = container == null ? null : container.getSubLevel(driver.carrier);
        if (plot == null || ship == null || ship.isRemoved()) {
            // nothing to judge by: its ship is not loaded (the driver keeps its last delta, and the far end of a holder
            // whose entity did not tick is placed at the end of the tick)
            return false;
        }
        return !samePose(now, IPShipPortalAnchors.fromPlot(plot, ship.logicalPose()));
    }

    /** Whether two states of one end are in one place, turned the same way. */
    private static boolean samePose(final UnilateralPortalState a, final UnilateralPortalState b) {
        return a.position().distanceToSqr(b.position()) < MOVED * MOVED
                && a.getAxisW().distanceToSqr(b.getAxisW()) < MOVED * MOVED
                && a.getAxisH().distanceToSqr(b.getAxisH()) < MOVED * MOVED;
    }

    /** A portal whose ends may be placed on ships here (see the class comment). */
    private static boolean placeable(final Portal portal) {
        if (portal.level().isClientSide() || portal.getIsGlobal() || portal.isRemoved()
                || portal instanceof BreakablePortalEntity || !IPShipPortals.isEnabled()
                || !IPPortalShipSettings.of(portal).mountable()) {
            return false;
        }
        final Portal holder = portal.getAnimationHolder();
        return holder == null || (onlyOurs(holder.animation.thisSideAnimations) && onlyOurs(holder.animation.otherSideAnimations));
    }

    private static boolean onlyOurs(final java.util.List<PortalAnimationDriver> drivers) {
        for (final PortalAnimationDriver d : drivers) {
            if (!(d instanceof IPShipPortalDriver)) {
                return false;
            }
        }
        return true;
    }

    /** The ship whose plot holds {@code pos}, or null (a world position, a ship gone or a held Pocket build). */
    @Nullable
    private static ServerSubLevel shipAt(final net.minecraft.world.level.Level level, final Vec3 pos) {
        if (!IPSableCompatHelper.isPlotSpacePosition(pos.x, pos.z)) {
            return null;
        }
        final SubLevel ship = Sable.HELPER.getContaining(level, pos);
        return ship instanceof final ServerSubLevel server && !server.isRemoved() && !IPPymCompat.isHeldBuild(server)
                ? server : null;
    }
}
