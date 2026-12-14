/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * Ranges through portals (`docs/lessons/api/parts-and-links.md`, R3): how far apart two points are by the shortest path through at
 * most one portal, either way through it. From A to the nearest point of the portal's area to where the straight line from A to B (seen
 * back through the portal) crosses its plane, then from that point's image on the far side to B. A must be in front of
 * the portal and B in front of its exit; mirrors do not count. Points on ships are taken where the ship is in its world.
 * Server side; the list of a level's portals is gathered at most once a tick, so asking often (links polled every
 * tick) costs a walk over that short list.
 */
public final class IPPortalReach {
    private static final boolean SABLE = ModList.get().isLoaded("sable");

    private record Gathered(long tick, List<Portal> portals) {
    }

    /** Server thread only: each level's portals, gathered in the tick named. */
    private static final Map<ResourceKey<Level>, Gathered> GATHERED = new HashMap<>();

    private IPPortalReach() {
    }

    /** The teleporting portals of {@code level}, entities and global ones, mirrors left out; gathered once a tick. */
    public static List<Portal> portalsOf(final ServerLevel level) {
        final long tick = level.getServer().getTickCount();
        final Gathered gathered = GATHERED.get(level.dimension());
        if (gathered != null && gathered.tick() == tick) {
            return gathered.portals();
        }
        final List<Portal> portals = new ArrayList<>();
        for (final Entity entity : level.getAllEntities()) {
            if (entity instanceof final Portal portal && counts(portal)) {
                portals.add(portal);
            }
        }
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (counts(portal)) {
                portals.add(portal);
            }
        }
        GATHERED.put(level.dimension(), new Gathered(tick, portals));
        return portals;
    }

    private static boolean counts(final Portal portal) {
        return !(portal instanceof Mirror) && !portal.isRemoved() && portal.isTeleportable() && portal.getDestDim() != null;
    }

    /** Where the block at {@code pos} is in its world: its centre, taken off the ship it is on. */
    public static Vec3 worldPos(final Level level, final BlockPos pos) {
        return inWorld(level, Vec3.atCenterOf(pos));
    }

    public static Vec3 inWorld(final Level level, final Vec3 point) {
        return SABLE ? qouteall.imm_ptl.core.compat.sable_integration.IPShipWorldPositions.inWorld(level, point) : point;
    }

    /** The portals of {@code level} within {@code range} of {@code pos}, with {@code pos} in front, into {@code to} (any when null). */
    public static List<Portal> portalsNear(final ServerLevel level, final Vec3 pos, final double range,
                                           @Nullable final ResourceKey<Level> to) {
        final List<Portal> near = new ArrayList<>(2);
        for (final Portal portal : portalsOf(level)) {
            if ((to == null || to == portal.getDestDim()) && portal.isInFrontOfPortal(pos)
                    && portal.getDistanceToNearestPointInPortal(pos) <= range) {
                near.add(portal);
            }
        }
        return near;
    }

    /**
     * The portals of any level that lead into {@code level} with {@code pos} in front of their exit, their exit within
     * {@code range} of it: a path from them reaches {@code pos} as one from {@code pos} reaches back through them (a
     * portal is a window both ways, though it takes things one way).
     */
    public static List<Portal> portalsInto(final ServerLevel level, final Vec3 pos, final double range) {
        final List<Portal> into = new ArrayList<>(2);
        for (final ServerLevel source : level.getServer().getAllLevels()) {
            for (final Portal portal : portalsOf(source)) {
                if (portal.getDestDim() != level.dimension()) {
                    continue;
                }
                final Vec3 back = portal.inverseTransformPoint(pos);
                if (!portal.isInFrontOfPortal(back)
                        && portal.getDistanceToNearestPointInPortal(back) * portal.getScale() <= range) {
                    into.add(portal);
                }
            }
        }
        return into;
    }

    /**
     * The path from {@code a} (in front of {@code portal}) to {@code b} (in front of its exit) through the portal, or
     * {@link Double#POSITIVE_INFINITY} when either is on the wrong side.
     */
    public static double pathLength(final Portal portal, final Vec3 a, final Vec3 b) {
        if (!portal.isInFrontOfPortal(a)) {
            return Double.POSITIVE_INFINITY;
        }
        final Vec3 bBack = portal.inverseTransformPoint(b);
        if (portal.isInFrontOfPortal(bBack)) {
            return Double.POSITIVE_INFINITY;
        }
        final Vec3 through = throughPoint(portal, a, bBack);
        return a.distanceTo(through) + portal.transformPoint(through).distanceTo(b);
    }

    /**
     * Where the path from {@code a} to {@code b} goes through {@code portal} (on its near side): where the straight line
     * from {@code a} to {@code b} seen back through the portal crosses its plane, held to its area. For a thing
     * that cares where a signal comes from (a receiver pointing at it).
     */
    public static Vec3 throughPoint(final Portal portal, final Vec3 a, final Vec3 bBack) {
        final double da = portal.getDistanceToPlane(a);
        final double db = portal.getDistanceToPlane(bBack);
        final double t = da == db ? 0.0 : da / (da - db);
        return portal.getNearestPointInPortal(a.add(bBack.subtract(a).scale(t)));
    }

    /**
     * The shortest distance from {@code a} in {@code levelA} to {@code b} in {@code levelB}, straight (same level) or
     * through one portal, if it is at most {@code max}; empty otherwise.
     */
    public static OptionalDouble distance(final ServerLevel levelA, final Vec3 a, final Level levelB, final Vec3 b, final double max) {
        double best = levelA == levelB ? a.distanceTo(b) : Double.POSITIVE_INFINITY;
        if (best > max) {
            for (final Portal portal : portalsNear(levelA, a, max, levelB.dimension())) {
                best = Math.min(best, pathLength(portal, a, b));
            }
            // and the other way through a portal of B's level that leads to A's
            for (final Portal portal : portalsInto(levelA, a, max)) {
                if (portal.getOriginDim() == levelB.dimension()) {
                    best = Math.min(best, pathLength(portal, b, a));
                }
            }
        }
        return best <= max ? OptionalDouble.of(best) : OptionalDouble.empty();
    }
}
