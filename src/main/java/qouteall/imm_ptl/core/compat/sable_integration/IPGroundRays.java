/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import com.google.common.collect.MapMaker;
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
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleCut;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddleInteraction;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

/**
 * The ground rays of wheels and tracks on a ship straddling a portal (server): Offroad's wheel mounts (Create
 * Aeronautics), Create: Tracks and its fork Tracks+, Bits 'n' Tracks.
 * <p>
 * None of them is a collider: each physics tick they cast rays (straight down, and Tracks+ also ahead) from the wheel or
 * track for the ground, and their suspension, drive, brakes and grip come from what the rays hit and the block hit. They
 * cast in the ship's own level, where past the plane of a portal the ship straddles they find whatever is behind the
 * portal, not the ground its far half stands on: a wheel there went limp, a track read the rock behind a portal as a
 * fully compressed spring and threw the ship back out. So during the cast the space past each such plane is read in the
 * destination ({@link IPPortalTerrain}), and the hit is handed back in the own level's world frame, which they expect for
 * terrain. Its block position stays the destination's, in an instance of our own that the mods pass on unchanged to
 * their read of the block (friction, grip): {@link #levelOf} recognises it by identity and names the level it is in.
 */
public final class IPGroundRays {
    /** Test switch: ground rays read only their own level, as the mods alone do. */
    private static final boolean DISABLED = IPRevampedIds.flag("debug.noGroundRays");

    /**
     * Block positions of hits found in a destination, by identity (weak keys compare by identity), and the level each is
     * in. An entry goes once the mod drops the hit.
     */
    private static final ConcurrentMap<BlockPos, Level> FAR_BLOCKS = new MapMaker().weakKeys().makeMap();

    private IPGroundRays() {
    }

    /**
     * A ground ray of {@code machine} (a wheel or track on a ship), cast past the portals its ship straddles: unchanged
     * unless it reaches past one.
     *
     * @param context  in plot space or world space; its ship ignoring is kept
     * @param original casts a context in {@code level}, as the mod does
     */
    public static BlockHitResult clip(final Level level, final BlockEntity machine, final ClipContext context,
                                      final Function<ClipContext, BlockHitResult> original) {
        if (!active(level)) {
            return original.apply(context);
        }
        return clip(level, Sable.HELPER.getContaining(machine), context, original);
    }

    /** {@link #clip(Level, BlockEntity, ClipContext, Function)} for a ray of machinery on {@code ship}. */
    public static BlockHitResult clip(final Level level, @Nullable final SubLevel ship, final ClipContext context,
                                      final Function<ClipContext, BlockHitResult> original) {
        final List<IPPortalTerrain.Side> sides = ship == null || !active(level) ? List.of() : sidesOf(ship);
        if (sides.isEmpty()) {
            return original.apply(context);
        }
        final List<IPPortalTerrain.Side> previous = IPPortalTerrain.begin(sides);
        try {
            return clipPast(level, ship, context, original);
        } finally {
            IPPortalTerrain.end(previous);
        }
    }

    /**
     * @return the level the block at {@code pos} is in: a destination for a position a ground ray found there, else
     * {@code level}
     */
    public static Level levelOf(final Level level, final BlockPos pos) {
        if (pos == null || FAR_BLOCKS.isEmpty()) {
            return level;
        }
        final Level far = FAR_BLOCKS.get(pos);
        return far != null ? far : level;
    }

    private static boolean active(final Level level) {
        return !DISABLED && level instanceof ServerLevel && IPStraddle.isAvailable();
    }

    /** @return the far sides of every portal {@code ship} straddles, or an empty list: nothing to read past */
    private static List<IPPortalTerrain.Side> sidesOf(final SubLevel ship) {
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

    private static BlockHitResult clipPast(final Level level, final SubLevel ship, final ClipContext context,
                                           final Function<ClipContext, BlockHitResult> original) {
        Vec3 from = context.getFrom();
        Vec3 to = context.getTo();
        if (IPSableCompatHelper.isPlotSpacePosition(from.x, from.z)) {
            final Pose3dc pose = IPStraddleInteraction.raycastPose(level, ship);
            from = pose.transformPosition(from);
            to = pose.transformPosition(to);
        }
        if (!IPPortalTerrain.reaches(from, to)) {
            return original.apply(context);
        }
        final BlockHitResult found = IPPortalTerrain.alongRay(level, from, to, (in, a, b) -> {
            final ClipContext leg = new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
            ignoreAs(context, leg);
            final BlockHitResult hit = in == level ? original.apply(leg) : in.clip(leg);
            if (hit.getType() == HitResult.Type.MISS) {
                return null;
            }
            return in == level ? hit : farHit(in, inWorldFrame(in, hit));
        }, IPPortalTerrain::unmapHit);
        if (found != null) {
            return found;
        }
        final Vec3 dir = context.getFrom().subtract(context.getTo());
        return BlockHitResult.miss(context.getTo(), Direction.getNearest(dir.x, dir.y, dir.z), BlockPos.containing(context.getTo()));
    }

    /** {@code leg} ignores the ships and the level {@code context} ignores. */
    private static void ignoreAs(final ClipContext context, final ClipContext leg) {
        final ClipContextExtension from = (ClipContextExtension) context;
        final ClipContextExtension to = (ClipContextExtension) leg;
        to.sable$setIgnoredSubLevel(from.sable$getIgnoredSubLevel());
        to.sable$setSubLevelIgnoring(from.sable$getSubLevelIgnoring());
        to.sable$setIgnoreMainLevel(from.sable$isIgnoreMainLevel());
    }

    /** @return {@code hit} of {@code level} with a block position of our own, remembered as in {@code level} */
    private static BlockHitResult farHit(final Level level, final BlockHitResult hit) {
        final BlockPos at = hit.getBlockPos();
        final BlockPos pos = new BlockPos(at.getX(), at.getY(), at.getZ());
        FAR_BLOCKS.put(pos, level);
        return new BlockHitResult(hit.getLocation(), hit.getDirection(), pos, hit.isInside());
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
}
