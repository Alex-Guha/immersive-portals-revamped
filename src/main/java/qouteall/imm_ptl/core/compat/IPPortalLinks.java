/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import iprevamped.api.IPPortalLinkAPI;
import iprevamped.api.PortalMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.McHelper;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.q_misc_util.my_util.DQuaternion;
import qouteall.imm_ptl.core.portal.PortalState;
import qouteall.imm_ptl.core.portal.animation.UnilateralPortalState;
import org.joml.Quaterniond;
import java.util.Objects;

import java.util.UUID;

/** The implementation of {@code iprevamped.api.IPPortalLinkAPI} (no promise: only the API class is one). */
public final class IPPortalLinks {
    private static final double ON_GRID = 1.0e-4;
    /**
     * How far (radians, about) a map's turn may be from a whole-block turn and still be taken as it. Ship plots and the
     * world are block grids, so a portal between them turns by whole blocks; what is left is noise from a ship's pose
     * (in saves: 1e-4 to 2.2e-4 rad, in the mounted side's place on its plot or the fixed side generated from it).
     */
    private static final double GRID_TURN = 1.0e-3;
    private static final boolean SABLE = net.neoforged.fml.ModList.get().isLoaded("sable");

    private IPPortalLinks() {
    }

    /** The portal {@code id} in {@code level}: a portal entity or a global portal; null when not loaded there. */
    @Nullable
    public static Portal find(final Level level, final UUID id) {
        final Entity entity = level instanceof final ServerLevel server ? server.getEntity(id) : McHelper.getEntityByUUID(level, id);
        if (entity instanceof final Portal portal) {
            return portal;
        }
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (portal.getUUID().equals(id)) {
                return portal;
            }
        }
        return null;
    }

    @Nullable
    public static Level levelOf(final Level near, final ResourceKey<Level> dimension) {
        if (near.dimension() == dimension) {
            return near;
        }
        if (near instanceof final ServerLevel server) {
            return server.getServer().getLevel(dimension);
        }
        return near.isClientSide() ? ClientLevels.optional(dimension) : null;
    }

    /**
     * A portal between two frames, a near block's and a far block's: each the plot of the ship that carries that side
     * of the portal, or the world for a side fixed in it. Blocks in those frames stay put relative to each other
     * however the ships fly, so {@code map} (near frame to far frame) is fixed. For a portal on no ship, the portal's own
     * map between world positions.
     *
     * @param planePoint  a point of the portal's plane, in the near frame
     * @param planeNormal the plane's normal (the side the portal is entered from), in the near frame
     */
    public record Framed(Portal portal, PortalMap map, Vec3 planePoint, Vec3 planeNormal, @Nullable UUID nearShip, @Nullable UUID farShip) {
        public Vec3 toFar(final Vec3 near) {
            return this.map.mapPoint(near);
        }

        public Vec3 toNear(final Vec3 far) {
            return this.map.unmapPoint(far);
        }

        /** How far along {@code from} to {@code to} (near frame) the plane is, in (0, 1); NaN when it does not cross. */
        public double crossing(final Vec3 from, final Vec3 to) {
            final double along = to.subtract(from).dot(this.planeNormal);
            if (Math.abs(along) < 1.0e-9) {
                return Double.NaN;
            }
            final double t = this.planePoint.subtract(from).dot(this.planeNormal) / along;
            return t > 0 && t < 1 ? t : Double.NaN;
        }
    }

    /** {@code portal}'s two sides in their frames; null while a ship side's place on its ship is not known. */
    @Nullable
    public static Framed framed(final Portal portal) {
        if (portal instanceof Mirror) {
            return null;
        }
        final UnilateralPortalState own;
        final UnilateralPortalState far;
        UUID ownShip = null;
        UUID farShip = null;
        if (SABLE && qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals.isShipMounted(portal)) {
            final qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals.FramedSides sides =
                    qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals.framedSides(portal);
            if (sides == null || qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortals.hasScaledCarrier(portal)) {
                return null;
            }
            own = sides.own();
            far = sides.far();
            ownShip = sides.ownCarrier();
            farShip = sides.farCarrier();
        } else {
            own = portal.getThisSideState();
            far = portal.getOtherSideState();
        }
        final PortalState state = UnilateralPortalState.combine(own, far);
        final DQuaternion rotation = state.rotation;
        // a ship side's place in its plot carries noise from the ship's pose: taken as the whole-block turn it is
        // near, or the noise times a plot's far-off coordinates (about 2e7) moves blocks off the grid
        final PortalMap map = PortalMap.of(state.fromPos, state.toPos,
                gridTurn(new Quaterniond(rotation.getX(), rotation.getY(), rotation.getZ(), rotation.getW())), state.scaling);
        return new Framed(portal, map, own.position(), own.getNormal(), ownShip, farShip);
    }

    /**
     * {@code turn}, or the whole-block turn (one of the 24 that take the axes onto axes) within {@link #GRID_TURN} of
     * it, exactly.
     */
    static Quaterniond gridTurn(final Quaterniond turn) {
        final double[] m = new org.joml.Matrix3d().set(turn.normalize(new Quaterniond())).get(new double[9]);
        for (int i = 0; i < 9; i++) {
            final double whole = Math.rint(m[i]);
            if (Math.abs(m[i] - whole) > GRID_TURN) {
                return turn;
            }
            m[i] = whole;
        }
        final org.joml.Matrix3d grid = new org.joml.Matrix3d().set(m);
        return Math.abs(grid.determinant() - 1.0) > 1.0e-9 ? turn : new Quaterniond().setFromNormalized(grid);
    }

    /** The ship whose plot holds {@code pos}, or null for a block of the world. */
    @Nullable
    public static UUID shipAt(final Level level, final BlockPos pos) {
        if (!SABLE) {
            return null;
        }
        final qouteall.imm_ptl.core.compat.portal_pieces.IPPortalFrame frame =
                qouteall.imm_ptl.core.compat.portal_pieces.IPPortalShipFrames.frameAt(level, pos);
        return frame == null ? null : frame.ship();
    }

    /** Whether {@code near} rides with {@code framed}'s near side and {@code far} with its far side. */
    public static boolean carriedBy(final Framed framed, final Level nearLevel, final BlockPos near, final Level farLevel, final BlockPos far) {
        return Objects.equals(shipAt(nearLevel, near), framed.nearShip()) && Objects.equals(shipAt(farLevel, far), framed.farShip());
    }

    /**
     * {@code portal} between {@code near} and {@code far}: null when it does not lead to {@code far}'s level, when either
     * block does not ride with its side of the portal (a block on a ship through a portal fixed in the world, or the
     * other way round: their distance changes as the ship flies), or while a ship side's place is not known.
     */
    @Nullable
    public static Framed between(final Level nearLevel, final BlockPos near, final Portal portal, final Level farLevel, final BlockPos far) {
        if (portal.isRemoved() || portal.getDestDim() != farLevel.dimension()) {
            return null;
        }
        final Framed framed = framed(portal);
        return framed != null && carriedBy(framed, nearLevel, near, farLevel, far) ? framed : null;
    }

    /** A link of {@code near} found: the far level and block, and the portal between their frames. */
    public record Linked(Level level, BlockPos pos, Framed framed) {
        public Portal portal() {
            return this.framed.portal();
        }
    }

    /** Where {@code target} is, seen from {@code near} in {@code level}; null when it cannot be now ({@link #between}). */
    @Nullable
    public static Linked link(final Level level, final BlockPos near, final IPPortalLinkAPI.PortalTarget target) {
        final Portal portal = find(level, target.portal());
        if (portal == null || portal.isRemoved() || portal.getDestDim() != target.dimension()) {
            return null;
        }
        final Level far = levelOf(level, target.dimension());
        if (far == null || !far.isLoaded(target.pos())) {
            return null;
        }
        final Framed framed = between(level, near, portal, far, target.pos());
        return framed == null ? null : new Linked(far, target.pos(), framed);
    }

    @Nullable
    public static IPPortalLinkAPI.Resolved resolve(final Level level, final BlockPos near, final IPPortalLinkAPI.PortalTarget target) {
        final Linked linked = link(level, near, target);
        return linked == null ? null : new IPPortalLinkAPI.Resolved(linked.level(), linked.pos(), linked.portal(), linked.framed().map());
    }

    /** Whether {@code map} takes blocks onto blocks keeping their orientation: unscaled, unturned, on the block grid. */
    public static boolean mapsBlocks(final PortalMap map) {
        if (map.isScaled()) {
            return false;
        }
        final org.joml.Quaterniondc rotation = map.rotation();
        if (Math.abs(Math.abs(rotation.w()) - 1.0) > 1.0e-9) {
            return false;
        }
        final Vec3 offset = map.mapPoint(Vec3.ZERO);
        return Math.abs(offset.x - Math.rint(offset.x)) < ON_GRID && Math.abs(offset.y - Math.rint(offset.y)) < ON_GRID
                && Math.abs(offset.z - Math.rint(offset.z)) < ON_GRID;
    }

    /** {@code far} (a block in the far frame) seen back through {@code map}, in the near frame. */
    public static BlockPos unfold(final PortalMap map, final BlockPos far) {
        return BlockPos.containing(map.unmapPoint(Vec3.atCenterOf(far)));
    }

    /** A point of {@code level} (in a ship's plot or the world) where it is in the world. */
    public static Vec3 inWorld(final Level level, final Vec3 point) {
        return IPPortalReach.inWorld(level, point);
    }

    /** Client-only lookups, loaded only on the client. */
    private static final class ClientLevels {
        @Nullable
        static Level optional(final ResourceKey<Level> dimension) {
            return qouteall.imm_ptl.core.ClientWorldLoader.getOptionalWorld(dimension);
        }
    }
}
