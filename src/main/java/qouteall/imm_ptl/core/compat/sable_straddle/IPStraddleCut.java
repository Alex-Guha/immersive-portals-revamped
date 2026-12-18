/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 * The block keep-filter and per-box trim at the portal plane follow IPSable 0.5.0's IplStraddleBlockClipMixin and
 * IplStraddleCollisionClip by r2smith141 (Apache License 2.0).
 */
package qouteall.imm_ptl.core.compat.sable_straddle;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.List;

/**
 * Which blocks of a straddling ship are past its portal plane, for entity collision in the ship's own world
 * (docs/lessons/straddle-entities.md): there, the part of the ship that is through the portal is not drawn and must not be
 * solid either. A block counts as cut away when all of it is past the plane; one crossing the plane stays solid.
 * Server: the straddle sessions; client: their copy. Both sides compute entity collision (players on the client).
 */
public final class IPStraddleCut {
    /** How far a block may reach over the plane and still count as on its own side (touching is not crossing). */
    private static final double TOUCH = 1.0e-4;
    private IPStraddleCut() {
    }

    /**
     * Keep planes of a ship in its plot space, as {nx, ny, nz, d}: plot points p with {@code n . p + d >= 0} are kept.
     *
     * @return null when the block at {@code pos} is wholly kept, {@link #CUT} when it is wholly past a plane,
     * otherwise the planes it crosses (its collision boxes must be trimmed)
     */
    @org.jetbrains.annotations.Nullable
    public static List<double[]> classify(final List<double[]> localPlanes, final BlockPos pos) {
        List<double[]> crossing = null;
        for (final double[] plane : localPlanes) {
            final double s = plane[0] * (pos.getX() + 0.5) + plane[1] * (pos.getY() + 0.5) + plane[2] * (pos.getZ() + 0.5) + plane[3];
            final double support = 0.5 * (Math.abs(plane[0]) + Math.abs(plane[1]) + Math.abs(plane[2]));
            if (s + support <= TOUCH) {
                return CUT;
            }
            if (s - support < -TOUCH) {
                if (crossing == null) {
                    crossing = new ArrayList<>(1);
                }
                crossing.add(plane);
            }
        }
        return crossing;
    }

    /**
     * A trimmed box thinner than this along the cut is dropped. A ship resting against something at the plane sits a
     * few millimetres past it (contact skin), which left a sliver of every block there on the far side; Sable's entity
     * collision lets an entity through a sliver lying on top of other blocks, so the far half under it held nothing.
     */
    private static final double MIN_KEPT_THICKNESS = 1.0e-2;

    /** {@link #classify} result for a block wholly past a plane. */
    public static final List<double[]> CUT = List.of();

    /**
     * Trims one box of a block that crosses cut planes to the kept side: exactly when a plane is axis-aligned in the
     * ship's frame (within 45 degrees, along its dominant axis), otherwise the box is dropped only when it is wholly
     * past the plane.
     *
     * @param min    the box's minimum corner relative to the block's corner, trimmed in place
     * @param max    the box's maximum corner relative to the block's corner, trimmed in place
     * @param pos    the block's plot position
     * @param planes the planes the block crosses ({@link #classify}), in plot space
     * @return false when nothing of the box is kept
     */
    public static boolean trimBox(final double[] min, final double[] max, final BlockPos pos, final List<double[]> planes) {
        for (final double[] plane : planes) {
            // the plane in block-local coordinates (the boxes are relative to the block's corner)
            final double d = plane[3] + plane[0] * pos.getX() + plane[1] * pos.getY() + plane[2] * pos.getZ();
            int axis = 0;
            for (int i = 1; i < 3; i++) {
                if (Math.abs(plane[i]) > Math.abs(plane[axis])) {
                    axis = i;
                }
            }
            final double n = plane[axis];
            if (Math.abs(n) < 0.7) {
                // steeper than 45 degrees to every axis: drop the box only when it is wholly past the plane
                boolean anyKept = false;
                for (int i = 0; i < 8 && !anyKept; i++) {
                    final double x = (i & 1) == 0 ? min[0] : max[0], y = (i & 2) == 0 ? min[1] : max[1], z = (i & 4) == 0 ? min[2] : max[2];
                    anyKept = plane[0] * x + plane[1] * y + plane[2] * z + d > 1.0e-4;
                }
                if (!anyKept) {
                    return false;
                }
                continue;
            }
            // cut along the plane's dominant axis where the plane passes the box's centre line (a ship always sits at a
            // slight tilt; the error is tan(tilt) times half the box)
            double lateral = d;
            for (int i = 0; i < 3; i++) {
                if (i != axis) {
                    lateral += plane[i] * 0.5 * (min[i] + max[i]);
                }
            }
            final double t = -lateral / n;
            if (n > 0) {
                min[axis] = Math.max(min[axis], t);
            } else {
                max[axis] = Math.min(max[axis], t);
            }
            if (max[axis] - min[axis] < MIN_KEPT_THICKNESS) {
                return false;
            }
        }
        return true;
    }

    /**
     * @return the ship of {@code level} whose plot holds block position {@code pos}, or null
     */
    @org.jetbrains.annotations.Nullable
    public static SubLevel shipAt(final Level level, final BlockPos pos) {
        final SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        final LevelPlot plot = container.getPlot(new ChunkPos(pos));
        return plot == null ? null : plot.getSubLevel();
    }

    /**
     * @return the world plane (point, normal kept side) in the plot space of {@code pose}, as {nx, ny, nz, d}
     */
    public static double[] toLocal(final Pose3dc pose, final Vec3 point, final Vec3 normal) {
        final Vector3d n = pose.orientation().transformInverse(new Vector3d(normal.x, normal.y, normal.z));
        final Vec3 p = pose.transformPositionInverse(point);
        return new double[]{n.x, n.y, n.z, -(n.x * p.x + n.y * p.y + n.z * p.z)};
    }

    /**
     * @return the keep planes, in plot space at {@code pose}, of {@code ship} straddling out of {@code level} (its own),
     * empty when it does not straddle
     */
    public static List<double[]> sourceLocalPlanes(final Level level, final SubLevel ship, final Pose3dc pose) {
        final List<double[]> planes = level.isClientSide()
                ? qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.keepPlanesOf(ship)
                : serverKeepPlanes(level, ship);
        if (planes.isEmpty()) {
            return List.of();
        }
        final List<double[]> local = new ArrayList<>(planes.size());
        for (final double[] plane : planes) {
            local.add(toLocal(pose, new Vec3(plane[0], plane[1], plane[2]), new Vec3(plane[3], plane[4], plane[5])));
        }
        return local;
    }

    /**
     * @return whether any straddle session concerns {@code level} as the ship's own dimension (fast check)
     */
    public static boolean anyFrom(final Level level) {
        return level.isClientSide() ? !qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.isEmpty()
                : IPStraddleSessions.anyFrom(level);
    }

    /**
     * @param pos a plot-space block position in {@code level}
     * @return whether that block belongs to a ship straddling a portal out of {@code level} and is wholly past the plane
     */
    public static boolean isCutAway(final Level level, final BlockPos pos) {
        if (level.isClientSide() ? qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.isEmpty()
                : !IPStraddleSessions.anyFrom(level)) {
            return false;
        }
        final SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return false;
        }
        final LevelPlot plot = container.getPlot(new ChunkPos(pos));
        if (plot == null) {
            return false;
        }
        final SubLevel ship = plot.getSubLevel();
        if (ship == null) {
            return false;
        }
        final List<double[]> planes = level.isClientSide()
                ? qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.keepPlanesOf(ship)
                : serverKeepPlanes(level, ship);
        if (planes.isEmpty()) {
            return false;
        }
        final Pose3dc pose = ship.logicalPose();
        final Vec3 center = pose.transformPosition(Vec3.atCenterOf(pos));
        for (final double[] plane : planes) {
            final Vector3d local = pose.orientation().transformInverse(new Vector3d(plane[3], plane[4], plane[5]));
            // a block's half extent along the normal, in world units (a scaled ship's blocks are s wide)
            final double support = 0.5 * IPShipScale.of(pose) * (Math.abs(local.x) + Math.abs(local.y) + Math.abs(local.z));
            final double distance = plane[3] * (center.x - plane[0]) + plane[4] * (center.y - plane[1]) + plane[5] * (center.z - plane[2]);
            if (distance + support <= TOUCH) {
                return true;
            }
        }
        return false;
    }

    /**
     * A ship of another dimension straddling a portal into this one: its far half here is solid.
     *
     * @param keepPoint  a point of the destination plane
     * @param keepNormal the destination plane's normal towards the side where the far half is (kept side)
     * @param portal     the portal the ship straddles (an entity of the ship's own dimension)
     */
    public record Projection(SubLevel ship, IPPortalSimilarity map, Vec3 keepPoint, Vec3 keepNormal, java.util.UUID portal) {
        /**
         * @return the ship's world bounds mapped through the portal
         */
        public net.minecraft.world.phys.AABB mappedBounds() {
            final dev.ryanhcode.sable.companion.math.BoundingBox3dc box = this.ship.boundingBox();
            double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < 8; i++) {
                final Vec3 corner = this.map.mapPoint(new Vec3(
                        (i & 1) == 0 ? box.minX() : box.maxX(),
                        (i & 2) == 0 ? box.minY() : box.maxY(),
                        (i & 4) == 0 ? box.minZ() : box.maxZ()));
                minX = Math.min(minX, corner.x); minY = Math.min(minY, corner.y); minZ = Math.min(minZ, corner.z);
                maxX = Math.max(maxX, corner.x); maxY = Math.max(maxY, corner.y); maxZ = Math.max(maxZ, corner.z);
            }
            return new net.minecraft.world.phys.AABB(minX, minY, minZ, maxX, maxY, maxZ);
        }

        /**
         * @return the destination keep plane in the plot space of {@code mappedPose}, as {nx, ny, nz, d}
         */
        public double[] localPlane(final Pose3dc mappedPose) {
            return toLocal(mappedPose, this.keepPoint, this.keepNormal);
        }

        /**
         * @param mappedPose the ship's pose mapped into this dimension
         * @return whether any part of the block at plot position {@code pos} is past the destination plane
         */
        public boolean keepsBlock(final Pose3dc mappedPose, final BlockPos pos) {
            final Vec3 center = mappedPose.transformPosition(Vec3.atCenterOf(pos));
            final Vector3d local = mappedPose.orientation().transformInverse(
                    new Vector3d(this.keepNormal.x, this.keepNormal.y, this.keepNormal.z));
            final double support = 0.5 * IPShipScale.of(mappedPose) * (Math.abs(local.x) + Math.abs(local.y) + Math.abs(local.z));
            // a block only touching the plane is not past it
            return this.keepNormal.dot(center.subtract(this.keepPoint)) + support > TOUCH;
        }
    }

    /**
     * @return the ships of other dimensions straddling a portal into {@code level}
     */
    public static List<Projection> projectionsInto(final Level level) {
        if (level.isClientSide()) {
            return qouteall.imm_ptl.core.compat.sable_straddle.client.IPStraddleClientSessions.projectionsInto(level);
        }
        final List<Projection> projections = new ArrayList<>(1);
        IPStraddleSessions.forEach(session -> {
            if (session.dest == level && session.source != level && !session.ship.isRemoved()) {
                projections.add(new Projection(session.ship, session.map,
                        session.map.mapPoint(session.origin), session.map.mapDirection(session.normal), session.portal.getUUID()));
            }
        });
        return projections;
    }

    /**
     * Ships behind the portals an entity touches, mapped into the entity's world (docs/lessons/dimension-stack.md,
     * "Riders on a ship through a floor or ceiling"): the part of the entity past a portal's plane is in the
     * destination, and stands on that world's ships as IP's own collision lets it stand on that world's blocks. A player whose eye has crossed a
     * dimension stack's ceiling has the feet behind it, on a deck still below. Kept: blocks behind the portal's plane.
     *
     * @param portals the portals the entity touches (its portal collision entries)
     * @param bounds  the region of {@code level} to look in
     */
    public static List<Projection> behindPortals(final Level level, final List<qouteall.imm_ptl.core.portal.Portal> portals,
                                                 final net.minecraft.world.phys.AABB bounds) {
        List<Projection> projections = List.of();
        for (final qouteall.imm_ptl.core.portal.Portal portal : portals) {
            if (portal.getScale() != 1.0 || portal.getDestDim() == level.dimension()) {
                continue;
            }
            final Level dest = portal.getDestWorld();
            if (dest == null) {
                continue;
            }
            final IPPortalSimilarity isometry = IPPortalSimilarity.of(portal);
            double minX = Double.POSITIVE_INFINITY, minY = Double.POSITIVE_INFINITY, minZ = Double.POSITIVE_INFINITY;
            double maxX = Double.NEGATIVE_INFINITY, maxY = Double.NEGATIVE_INFINITY, maxZ = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < 8; i++) {
                final Vec3 corner = isometry.mapPoint(new Vec3(
                        (i & 1) == 0 ? bounds.minX : bounds.maxX,
                        (i & 2) == 0 ? bounds.minY : bounds.maxY,
                        (i & 4) == 0 ? bounds.minZ : bounds.maxZ));
                minX = Math.min(minX, corner.x); minY = Math.min(minY, corner.y); minZ = Math.min(minZ, corner.z);
                maxX = Math.max(maxX, corner.x); maxY = Math.max(maxY, corner.y); maxZ = Math.max(maxZ, corner.z);
            }
            final dev.ryanhcode.sable.companion.math.BoundingBox3d mapped =
                    new dev.ryanhcode.sable.companion.math.BoundingBox3d(minX, minY, minZ, maxX, maxY, maxZ);
            for (final SubLevel ship : dev.ryanhcode.sable.Sable.HELPER.getAllIntersecting(dest, mapped)) {
                if (ship.isRemoved()) {
                    continue;
                }
                if (projections.isEmpty()) {
                    projections = new ArrayList<>(1);
                }
                projections.add(new Projection(ship, isometry.inverse(), portal.getOriginPos(), portal.getNormal().scale(-1.0), portal.getUUID()));
            }
        }
        return projections;
    }

    /**
     * @return the projection of {@code ship} into {@code level}, or null when it has none there
     */
    @org.jetbrains.annotations.Nullable
    public static Projection projectionOf(final Level level, final SubLevel ship) {
        if (ship.getLevel() == level) {
            return null;
        }
        for (final Projection projection : projectionsInto(level)) {
            if (projection.ship() == ship) {
                return projection;
            }
        }
        return null;
    }

    /**
     * A ship straddling two portals into one level has a far half there past each of their exits; the one that
     * matters to something at {@code near} is the one whose exit is nearest (a far half reaches out from its exit). Not
     * the distance along the exit's plane: two exits facing each other on one line put an entity at either far half
     * on both exits' centre lines.
     *
     * @return the projection of {@code ship} into {@code level} whose far half {@code near} is next to, or null when
     * it has none there
     */
    @org.jetbrains.annotations.Nullable
    public static Projection projectionNear(final Level level, final SubLevel ship, final net.minecraft.world.phys.AABB near) {
        if (ship.getLevel() == level) {
            return null;
        }
        final Vec3 centre = near.getCenter();
        Projection best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (final Projection projection : projectionsInto(level)) {
            if (projection.ship() != ship) {
                continue;
            }
            final double score = centre.distanceToSqr(projection.keepPoint());
            if (score < bestScore) {
                best = projection;
                bestScore = score;
            }
        }
        return best;
    }

    /**
     * @return the projection whose far half the entity stands on or next to (its feet within a block of the mapped
     * bounds), or null
     */
    @org.jetbrains.annotations.Nullable
    public static Projection farHalfNear(final net.minecraft.world.entity.Entity entity) {
        final List<Projection> projections = projectionsInto(entity.level());
        if (projections.isEmpty()) {
            return null;
        }
        final Vec3 feet = entity.position().subtract(0.0, 0.2, 0.0);
        for (final Projection projection : projections) {
            if (projection.mappedBounds().inflate(1.0).contains(feet)) {
                return projection;
            }
        }
        return null;
    }

    /**
     * The block of a ship's far half under an entity's feet, for what vanilla reads from the block below (landing
     * effects such as bouncing on a hot-air envelope, fall damage, friction): the entity does not track a ship of
     * another level, so that block is not found otherwise.
     *
     * @param depth how far below the feet to look (vanilla: 0.2 for landing, 0.5 for friction)
     * @return the block state, or null when the entity is not above the far half of a ship
     */
    @org.jetbrains.annotations.Nullable
    public static net.minecraft.world.level.block.state.BlockState farHalfBlockUnder(
            final net.minecraft.world.entity.Entity entity, final double depth) {
        final FarHalfUnder under = farHalfUnder(entity, depth);
        return under == null ? null : under.state();
    }

    /**
     * @return the ship whose far half is under an entity's feet (as {@link #farHalfBlockUnder}), or null: the entity
     * stands on that ship, though it does not track it
     */
    @org.jetbrains.annotations.Nullable
    public static SubLevel farHalfShipUnder(final net.minecraft.world.entity.Entity entity, final double depth) {
        final FarHalfUnder under = farHalfUnder(entity, depth);
        return under == null ? null : under.ship();
    }

    private record FarHalfUnder(SubLevel ship, net.minecraft.world.level.block.state.BlockState state) {
    }

    @org.jetbrains.annotations.Nullable
    private static FarHalfUnder farHalfUnder(final net.minecraft.world.entity.Entity entity, final double depth) {
        final List<Projection> projections = projectionsInto(entity.level());
        if (projections.isEmpty()) {
            return null;
        }
        final Vec3 feet = entity.position().subtract(0.0, depth, 0.0);
        for (final Projection projection : projections) {
            if (!projection.mappedBounds().inflate(0.5).contains(feet)) {
                continue;
            }
            final Pose3dc mapped = projection.map().mapPose(projection.ship().logicalPose());
            final BlockPos pos = BlockPos.containing(mapped.transformPositionInverse(feet));
            if (!projection.keepsBlock(mapped, pos)) {
                continue;
            }
            final net.minecraft.world.level.block.state.BlockState state = projection.ship().getLevel().getBlockState(pos);
            if (!state.isAir()) {
                return new FarHalfUnder(projection.ship(), state);
            }
        }
        return null;
    }

    /**
     * @return {px, py, pz, nx, ny, nz} per session of {@code ship} out of {@code level}; points p with
     * {@code n . (x - p) >= 0} are kept
     */
    private static List<double[]> serverKeepPlanes(final Level level, final SubLevel ship) {
        final List<double[]> planes = new ArrayList<>(1);
        IPStraddleSessions.forEach(session -> {
            if (session.source == level && session.ship == ship) {
                planes.add(new double[]{session.origin.x, session.origin.y, session.origin.z,
                        -session.normal.x, -session.normal.y, -session.normal.z});
            }
        });
        return planes;
    }

    /**
     * The portals an entity touches while it collides with the ship at {@code pose} (plot space): ship blocks behind one of
     * them and in its opening do not collide ({@link #withPortalPlanes}). {@code seenThrough}, the portal the ship is seen
     * through, is left out: the ship's part behind it is what collides there.
     */
    public record PortalCut(Pose3dc pose, List<qouteall.imm_ptl.core.portal.Portal> portals,
                            qouteall.imm_ptl.core.portal.@org.jetbrains.annotations.Nullable Portal seenThrough) {
    }

    /** Above this many blocks of one box near a touched portal, the box is cut as a whole, as one block. */
    private static final int MAX_SPLIT_CELLS = 1024;

    /**
     * Like IP's own collision of an entity touching a portal (which leaves out this world's blocks behind the portal,
     * in its opening: that space belongs to the other side), ship blocks behind a touched portal and in its opening
     * (plus half a block, at most 10 blocks deep) do not collide: an entity walking into a portal is not stopped by a
     * ship sitting in the opening on the other side of the plane (one straddling it from the other face, say).
     *
     * @return {@code planes} with the plane of each portal of {@code cut} the block at plot position {@code pos} is
     * behind and in the opening of
     */
    public static List<double[]> withPortalPlanes(final List<double[]> planes, final PortalCut cut, final BlockPos pos) {
        List<double[]> result = planes;
        final Vec3 center = cut.pose().transformPosition(Vec3.atCenterOf(pos));
        for (final qouteall.imm_ptl.core.portal.Portal portal : cut.portals()) {
            if (portal == cut.seenThrough()) {
                continue;
            }
            final Vec3 rel = center.subtract(portal.getOriginPos());
            final double depth = rel.dot(portal.getNormal());
            if (depth > 1.0 || depth < -10.0
                    || Math.abs(rel.dot(portal.getAxisW())) > portal.getWidth() * 0.5 + 0.5
                    || Math.abs(rel.dot(portal.getAxisH())) > portal.getHeight() * 0.5 + 0.5) {
                continue;
            }
            if (result == planes) {
                result = new ArrayList<>(planes);
            }
            result.add(toLocal(cut.pose(), portal.getOriginPos(), portal.getNormal()));
        }
        return result;
    }

    /**
     * Trims a collision box of the block at plot position {@code pos} (relative to its corner) at the straddle planes
     * {@code planes} and, block by block, at the planes of the touched portals in {@code cut} ({@link #withPortalPlanes}).
     * Pym's indexed collision serves a box merged over several blocks under the first one's position (a ship's whole deck
     * under its corner block): tested at that position only, the deck under a portal on it stayed solid and an entity
     * stood on the portal. The part of such a box near a touched portal is cut into blocks for the test; the rest stays
     * one box. Adds what is kept to {@code out}, as {min x, y, z, max x, y, z}.
     */
    public static void trimNearPortals(final double[] min, final double[] max, final BlockPos pos, final List<double[]> planes,
                                       @org.jetbrains.annotations.Nullable final PortalCut cut, final List<double[]> out) {
        final int[] region = cut == null ? null : portalRegion(cut, pos, min, max);
        if (region == null) {
            final List<double[]> all = cut == null ? planes : withPortalPlanes(planes, cut, pos.offset(
                (int) Math.floor((min[0] + max[0]) * 0.5), (int) Math.floor((min[1] + max[1]) * 0.5),
                (int) Math.floor((min[2] + max[2]) * 0.5)));
            trimPiece(min, max, pos, all, out);
            return;
        }
        // split along each axis at the region's bounds; the piece inside it, block by block
        final double[][] at = new double[3][];
        for (int axis = 0; axis < 3; axis++) {
            at[axis] = new double[]{min[axis], Math.max(min[axis], Math.min(max[axis], region[axis])),
                Math.max(min[axis], Math.min(max[axis], region[axis + 3])), max[axis]};
        }
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                for (int k = 0; k < 3; k++) {
                    final double[] lo = {at[0][i], at[1][j], at[2][k]};
                    final double[] hi = {at[0][i + 1], at[1][j + 1], at[2][k + 1]};
                    if (hi[0] - lo[0] <= 1.0e-9 || hi[1] - lo[1] <= 1.0e-9 || hi[2] - lo[2] <= 1.0e-9) {
                        continue;
                    }
                    if (i != 1 || j != 1 || k != 1) {
                        trimPiece(lo, hi, pos, planes, out);
                        continue;
                    }
                    for (int x = (int) Math.floor(lo[0]); x < hi[0]; x++) {
                        for (int y = (int) Math.floor(lo[1]); y < hi[1]; y++) {
                            for (int z = (int) Math.floor(lo[2]); z < hi[2]; z++) {
                                final double[] cmin = {Math.max(lo[0], x), Math.max(lo[1], y), Math.max(lo[2], z)};
                                final double[] cmax = {Math.min(hi[0], x + 1), Math.min(hi[1], y + 1), Math.min(hi[2], z + 1)};
                                if (cmax[0] - cmin[0] > 1.0e-9 && cmax[1] - cmin[1] > 1.0e-9 && cmax[2] - cmin[2] > 1.0e-9) {
                                    trimPiece(cmin, cmax, pos, withPortalPlanes(planes, cut, pos.offset(x, y, z)), out);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void trimPiece(final double[] min, final double[] max, final BlockPos pos, final List<double[]> planes,
                                  final List<double[]> out) {
        final double[] lo = min.clone(), hi = max.clone();
        if (planes.isEmpty() || trimBox(lo, hi, pos, planes)) {
            out.add(new double[]{lo[0], lo[1], lo[2], hi[0], hi[1], hi[2]});
        }
    }

    /**
     * For a box over more than one block: the blocks whose centres may pass {@link #withPortalPlanes}'s test for a portal
     * of {@code cut}, as cell bounds relative to {@code pos} (min x, y, z, max x, y, z: a bounding box of them, clipped to
     * the box); null when the box is one block, meets none of them, or would split into too many blocks.
     */
    private static int @org.jetbrains.annotations.Nullable [] portalRegion(final PortalCut cut, final BlockPos pos,
                                                                        final double[] min, final double[] max) {
        if (max[0] - min[0] <= 1.0 + 1.0e-6 && max[1] - min[1] <= 1.0 + 1.0e-6 && max[2] - min[2] <= 1.0 + 1.0e-6) {
            return null;
        }
        final double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        final double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (final qouteall.imm_ptl.core.portal.Portal portal : cut.portals()) {
            if (portal == cut.seenThrough()) {
                continue;
            }
            // the centres the test takes: within the opening plus half a block, from 10 blocks behind to 1 in front
            final double w = portal.getWidth() * 0.5 + 0.5, h = portal.getHeight() * 0.5 + 0.5;
            for (int c = 0; c < 8; c++) {
                final Vec3 corner = portal.getOriginPos()
                    .add(portal.getAxisW().scale((c & 1) == 0 ? -w : w))
                    .add(portal.getAxisH().scale((c & 2) == 0 ? -h : h))
                    .add(portal.getNormal().scale((c & 4) == 0 ? -10.0 : 1.0));
                final Vec3 local = cut.pose().transformPositionInverse(corner);
                final double[] v = {local.x - pos.getX(), local.y - pos.getY(), local.z - pos.getZ()};
                for (int axis = 0; axis < 3; axis++) {
                    lo[axis] = Math.min(lo[axis], v[axis]);
                    hi[axis] = Math.max(hi[axis], v[axis]);
                }
            }
        }
        final int[] region = new int[6];
        long cells = 1;
        for (int axis = 0; axis < 3; axis++) {
            if (!(lo[axis] <= hi[axis])) {
                return null;
            }
            // blocks whose centre (c + 0.5) is within [lo, hi]
            final int from = Math.max((int) Math.ceil(lo[axis] - 0.5), (int) Math.floor(min[axis]));
            final int to = Math.min((int) Math.floor(hi[axis] - 0.5) + 1, (int) Math.ceil(max[axis]));
            if (to <= from) {
                return null;
            }
            region[axis] = from;
            region[axis + 3] = to;
            cells *= to - from;
        }
        return cells > MAX_SPLIT_CELLS ? null : region;
    }
}
