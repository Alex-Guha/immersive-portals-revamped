/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import iprevamped.api.IPStraddleAPI;
import iprevamped.api.PortalMap;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_straddle.IPPortalSimilarity;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCut;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleInteraction;

/** The ship parts of {@link IPPortalRays}, loaded only with Sable. */
final class IPPortalRayShips {
    private IPPortalRayShips() {
    }

    /**
     * A block of a far half hit by a ray.
     *
     * @param hit      as the ship's own level reports it (plot position and location)
     * @param level    the ship's own level, which holds the block
     * @param distance from the ray's start, in the world the ray is cast in
     */
    record FarHit(BlockHitResult hit, Level level, double distance) {
    }

    static Vec3 projectOut(final Level level, final Vec3 point) {
        return Sable.HELPER.projectOutOfSubLevel(level, point);
    }

    /**
     * @param start the ray's start as given (a plot position on a ship)
     * @param from  {@code start} in its world
     * @return where a ray starting on the far half of a straddling ship starts: in the destination, mapped through the
     * portal; null when it does not start on one (or the portal is scaled, or its destination is not loaded here)
     */
    @Nullable
    static IPPortalRays.Start farHalfStart(final Level level, final Vec3 start, final Vec3 from, final Vec3 direction) {
        final SubLevel ship = Sable.HELPER.getContaining(level, start);
        if (ship == null || ship.isRemoved()) {
            return null;
        }
        final IPStraddleAPI.ShipSession session = IPStraddleAPI.sessionAt(ship, from);
        if (session == null || session.map().isScaled()) {
            return null;
        }
        final Level dest = IPPortalRays.levelOf(level, session.destDim());
        if (dest == null) {
            return null;
        }
        final PortalMap map = session.map();
        return new IPPortalRays.Start(dest, map.mapPoint(from), map.mapDirection(direction).normalize(), map);
    }

    /**
     * @return the nearest block of a far half of a ship straddling into {@code level} along {@code from -> to} (world
     * positions of {@code level}), or null. Only the part past the portal plane is hit, as the far half is drawn and
     * collides; unscaled portals only.
     */
    @Nullable
    static FarHit farHalfHit(final Level level, final Vec3 from, final Vec3 to, final ClipContext.Block blocks,
                             final ClipContext.Fluid fluids) {
        FarHit best = null;
        for (final IPStraddleCut.Projection projection : IPStraddleCut.projectionsInto(level)) {
            final IPPortalSimilarity map = projection.map();
            final SubLevel ship = projection.ship();
            final Level shipLevel = ship.getLevel();
            if (map.isScaled() || shipLevel == null || ship.isRemoved()) {
                continue;
            }
            // as IPStraddlePick: a ray starting within the margin but outside the bounds finds nothing in AABB.clip
            final AABB reach = projection.mappedBounds().inflate(0.5);
            if (!reach.contains(from) && reach.clip(from, to).isEmpty()) {
                continue;
            }
            final Pose3dc pose = ship.logicalPose();
            final double[] plane = projection.localPlane(map.mapPose(pose));
            final ClipContext context = new ClipContext(map.unmapPoint(from), map.unmapPoint(to), blocks, fluids, CollisionContext.empty());
            ((ClipContextExtension) context).sable$setIgnoreMainLevel(true);
            ((ClipContextExtension) context).sable$setSubLevelIgnoring(other -> other != ship);
            final BlockHitResult hit = IPStraddleInteraction.withFarHalfRay(ship, plane, () -> shipLevel.clip(context));
            if (hit.getType() != HitResult.Type.BLOCK || IPStraddleCut.shipAt(shipLevel, hit.getBlockPos()) != ship) {
                continue;
            }
            final double distance = from.distanceTo(map.mapPoint(projectOut(shipLevel, hit.getLocation())));
            if (best == null || distance < best.distance()) {
                best = new FarHit(hit, shipLevel, distance);
            }
        }
        return best;
    }
}
