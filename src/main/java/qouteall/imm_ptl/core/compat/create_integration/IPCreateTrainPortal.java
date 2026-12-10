/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.create_integration;

import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalFaces;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalFrame;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalShipFrames;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipMount;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * A portal as a carriage's track sees it. A carriage on a ship stands in the ship's plot, about 2e7 from the world:
 * its anchors, wheel points and track nodes are all plot coordinates, while the portal entity stands in the world and
 * moves with the ship. Both are rigid against each other, so everything a crossing needs is constant in the plot; this
 * gives it in the track's coordinates on each side ({@link #near}: this side's ship, {@link #far}: the other side's,
 * null for a side fixed in the world, where the track's coordinates are the portal's own).
 * <p>
 * The plane comes from the mount, not from the portal entity through the ship's pose: on the client those two are a
 * frame apart on a moving ship, and the carriage would wobble against its own cut.
 */
public final class IPCreateTrainPortal {
    /** A portal normal this close to a plot axis lies on it (ship poses are worked out in doubles each tick). */
    private static final double AXIS_COS = 1.0 - 1.0e-3;

    private final Portal portal;
    private final @Nullable IPPortalFrame near;
    private final @Nullable IPPortalFrame far;

    private IPCreateTrainPortal(final Portal portal, final @Nullable IPPortalFrame near,
                                final @Nullable IPPortalFrame far) {
        this.portal = portal;
        this.near = near;
        this.far = far;
    }

    /** The frame of the track at {@code position} in {@code level}: its ship, or null in the world. */
    static @Nullable IPPortalFrame frameAt(final Level level, final Vec3 position) {
        return IPPortalFaces.SABLE ? IPPortalShipFrames.frameAt(level, BlockPos.containing(position)) : null;
    }

    /**
     * {@code pos}, given in the track's coordinates of a carriage copy at {@code copy}, in the world: through the pose of
     * the ship whose plot holds the copy, unchanged off ships. The ship comes from the copy, which always stands in its
     * plot, as {@code pos} may lie past the plot's chunks.
     */
    public static BlockPos inWorld(final Level level, final Vec3 copy, final BlockPos pos) {
        final IPPortalFrame frame = frameAt(level, copy);
        return frame == null ? pos : BlockPos.containing(frame.toWorld(Vec3.atCenterOf(pos)));
    }

    /** @return {@code portal} seen from a track in {@code near}, or null when its far ship is not loaded here */
    static @Nullable IPCreateTrainPortal of(final Portal portal, final @Nullable IPPortalFrame near) {
        final UUID farShip = IPShipPortals.farSideCarrier(portal);
        if (farShip == null) {
            return new IPCreateTrainPortal(portal, near, null);
        }
        final Level farLevel = IPPortalFaces.SABLE ? portal.getDestWorld() : null;
        final IPPortalFrame far = farLevel == null ? null : IPPortalShipFrames.frameOf(farLevel, farShip);
        return far == null ? null : new IPCreateTrainPortal(portal, near, far);
    }

    public Portal portal() {
        return portal;
    }

    /** Whether the track on either side is on a ship. */
    public boolean isThroughShip() {
        return near != null || far != null;
    }

    /** A point of the track's coordinates on this side, in the world. */
    public Vec3 toWorld(final Vec3 point) {
        return near == null ? point : near.toWorld(point);
    }

    /** A direction of the track's coordinates on this side, in the world. */
    public Vec3 toWorldDirection(final Vec3 direction) {
        return near == null ? direction : near.toWorldDirection(direction).normalize();
    }

    /** The plane's point, in the track's coordinates on this side. */
    public Vec3 origin() {
        if (near == null) {
            return portal.getOriginPos();
        }
        final IPShipMount mount = IPShipPortals.ownSideMount(portal);
        return mount != null ? mount.plotOrigin() : near.toLocal(portal.getOriginPos());
    }

    /** The plane's normal (the portal's facing), in the track's coordinates on this side. */
    public Vec3 normal() {
        if (near == null) {
            return portal.getNormal();
        }
        final Vec3 local = near.toLocalDirection(portal.getNormal()).normalize();
        final Vec3 axis = Vec3.atLowerCornerOf(Direction.getNearest(local.x, local.y, local.z).getNormal());
        return axis.dot(local) > AXIS_COS ? axis : local;
    }

    /** Signed distance of a point of the track's coordinates from the plane, positive in front of the portal. */
    public double distanceToPlane(final Vec3 point) {
        return point.subtract(origin()).dot(normal());
    }

    /** How far a point of the track's coordinates is from the portal's opening. */
    public double distanceToOpening(final Vec3 point) {
        return portal.getDistanceToNearestPointInPortal(toWorld(point));
    }

    /** A point of the track's coordinates on this side, through the portal, in the track's coordinates on the other. */
    public Vec3 through(final Vec3 point) {
        final Vec3 mapped = portal.transformPoint(toWorld(point));
        return far == null ? mapped : far.toLocal(mapped);
    }

    /**
     * Where a rider at {@code seat} comes out, in the world, whichever side the track is on. A player seated on a
     * carriage on a ship stands in the world: Sable moves them out of the plot within the tick. Sent into the plot, the
     * player had the chunks around that point tracked and ticketed by IP's teleport, the ship's plot chunks, and when
     * those went a few seconds later the client unloaded the ship (its carriage, and so its rider, stopped ticking: no
     * sneak, no controls) and the server dropped Sable's plot chunks into vanilla's unload queue, which they never
     * leave.
     */
    public Vec3 riderThrough(final Vec3 seat) {
        final boolean inPlot = near != null && IPPortalFaces.SABLE
            && IPPortalShipFrames.frameAt(portal.level(), net.minecraft.core.BlockPos.containing(seat)) != null;
        return portal.transformPoint(inPlot ? toWorld(seat) : seat);
    }

    /** The reverse of {@link #through}. */
    public Vec3 back(final Vec3 farPoint) {
        final Vec3 mapped = portal.inverseTransformPoint(far == null ? farPoint : far.toWorld(farPoint));
        return near == null ? mapped : near.toLocal(mapped);
    }

    /** A direction of the track's coordinates on this side, through the portal, in the other side's. */
    public Vec3 throughDirection(final Vec3 direction) {
        final Vec3 mapped = portal.transformLocalVecNonScale(toWorldDirection(direction));
        return far == null ? mapped : far.toLocalDirection(mapped).normalize();
    }
}
