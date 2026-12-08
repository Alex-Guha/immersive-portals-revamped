/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.mixinterface.clip_overwrite.ClipContextExtension;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_integration.IPPortalTerrain;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCut;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleInteraction;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Offroad's wheel mounts (Create Aeronautics) on a ship straddling a portal (server).
 * <p>
 * A wheel is no collider: each physics tick it casts three rays straight down from the wheel (in its ship's plot) for
 * the ground, and its suspension, drive, brakes and grip all come from what they hit. Sable casts them in the ship's own
 * level, where a wheel past the plane of a portal the ship straddles finds whatever is behind the portal, not the ground
 * its far half stands on: the wheel went limp until the whole ship had crossed, and a car stalled nose down on its hull
 * half through. So during the cast the space past each such plane is read in the destination ({@link IPPortalTerrain}),
 * and the hit is handed back in the ship's own level's world frame, which Offroad expects for terrain. The block hit
 * there is remembered, so that its friction is read in the world it is in.
 */
public final class IPWheelPortals {
    /** Test switch: wheels read only their own level, as Offroad alone does. */
    private static final boolean DISABLED = Boolean.getBoolean("ip_aeronautics.debug.noWheelPortals");

    /** A block a wheel's ray found past a portal: its position in {@code level}, the destination. */
    public record FarHit(Level level, BlockPos pos) {
    }

    private IPWheelPortals() {
    }

    /**
     * @return the far sides of every portal {@code wheel}'s ship straddles (server), or an empty list: nothing to read
     * past
     */
    private static List<IPPortalTerrain.Side> sidesOf(final BlockEntity wheel) {
        if (DISABLED || !(wheel.getLevel() instanceof ServerLevel) || !IPStraddle.isAvailable()) {
            return List.of();
        }
        final SubLevel ship = Sable.HELPER.getContaining(wheel);
        if (ship == null) {
            return List.of();
        }
        final List<IPStraddle.FarSide> far = IPStraddle.farSidesOf(ship);
        if (far.isEmpty()) {
            return List.of();
        }
        final List<IPPortalTerrain.Side> sides = new ArrayList<>(far.size());
        for (final IPStraddle.FarSide side : far) {
            sides.add(IPPortalTerrain.Side.of(side));
        }
        return sides;
    }

    /**
     * One of the wheel's ground rays ({@code context}: plot space, its own ship ignored), cast past the portals its ship
     * straddles: unchanged unless it reaches past one.
     *
     * @param original casts a context in the wheel's own level, as Offroad does
     * @param farHits  gets the block of each hit found in a destination
     */
    public static BlockHitResult clip(final Level level, final BlockEntity wheel, final ClipContext context,
                                      final Function<ClipContext, BlockHitResult> original, final List<FarHit> farHits) {
        final List<IPPortalTerrain.Side> sides = sidesOf(wheel);
        if (sides.isEmpty()) {
            return original.apply(context);
        }
        final List<IPPortalTerrain.Side> previous = IPPortalTerrain.begin(sides);
        try {
            return clipPast(level, Sable.HELPER.getContaining(wheel), context, original, farHits);
        } finally {
            IPPortalTerrain.end(previous);
        }
    }

    private static BlockHitResult clipPast(final Level level, final SubLevel ship, final ClipContext context,
                                           final Function<ClipContext, BlockHitResult> original, final List<FarHit> farHits) {
        final Pose3dc pose = IPStraddleInteraction.raycastPose(level, ship);
        final Vec3 from = pose.transformPosition(context.getFrom());
        final Vec3 to = pose.transformPosition(context.getTo());
        if (!IPPortalTerrain.reaches(from, to)) {
            return original.apply(context);
        }
        final BlockHitResult found = IPPortalTerrain.alongRay(level, from, to, (in, a, b) -> {
            final ClipContext leg = new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
            ((ClipContextExtension) leg).sable$setIgnoredSubLevel(ship);
            final BlockHitResult hit = in == level ? original.apply(leg) : in.clip(leg);
            if (hit.getType() == HitResult.Type.MISS) {
                return null;
            }
            if (in == level) {
                return hit;
            }
            farHits.add(new FarHit(in, hit.getBlockPos()));
            return inWorldFrame(in, hit);
        }, IPPortalTerrain::unmapHit);
        if (found != null) {
            return found;
        }
        final Vec3 dir = context.getFrom().subtract(context.getTo());
        return BlockHitResult.miss(context.getTo(), Direction.getNearest(dir.x, dir.y, dir.z), BlockPos.containing(context.getTo()));
    }

    /**
     * @return {@code hit} of {@code level} with its point and face in the world frame: a hit on a ship there is in that
     * ship's plot, which mapping through the portal cannot carry (its block position stays in the plot)
     */
    private static BlockHitResult inWorldFrame(final Level level, final BlockHitResult hit) {
        final Vec3 at = hit.getLocation();
        if (!IPSableCompatHelper.isPlotSpacePosition(at.x, at.z)) {
            return hit;
        }
        final SubLevel other = IPStraddleCut.shipAt(level, hit.getBlockPos());
        if (other == null) {
            return hit;
        }
        final Pose3dc pose = IPStraddleInteraction.raycastPose(level, other);
        final Vec3 face = pose.transformNormal(Vec3.atLowerCornerOf(hit.getDirection().getNormal()));
        return new BlockHitResult(pose.transformPosition(at), Direction.getNearest(face.x, face.y, face.z), hit.getBlockPos(), hit.isInside());
    }

    /** @return the far hit at {@code pos}, if the wheel's last cast found one there */
    @Nullable
    public static FarHit farHitAt(final List<FarHit> farHits, final BlockPos pos) {
        for (final FarHit hit : farHits) {
            if (hit.pos().equals(pos)) {
                return hit;
            }
        }
        return null;
    }
}
