/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.capabilities.BlockCapability;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Capabilities through a dimension stack's floor or ceiling: a flush opening, with no portal block to lend them
 * ({@link IPPortalCapabilities}). The plane lies on a block boundary with blocks right against it on both sides, so a
 * part against it asks for its neighbour's capability at the cell just behind the plane: outside the build height when
 * the plane is the world's edge (where {@code getBlockState} gives void air and the cell never counts as loaded), or a
 * hidden block when the stack's bounds move the plane into the world. That lookup is answered with the capability of
 * the block across the plane instead ({@code MixinBlockCapability_FlushOpenings}), and NeoForge's capability cache
 * takes such a cell as loaded while the part's own is ({@code MixinBlockCapabilityCache_StackPlanes}), so mods that look
 * up directly and mods that cache their neighbours connect alike. Only for a lookup on the cell's face towards the front
 * of the plane: a block behind the plane asking its own neighbours there still gets them. A block changing on either
 * side's layer against the plane tells the parts facing it at once ({@link #onBlockChanged}), as a portal block does.
 * Server only.
 */
public final class IPStackPlaneCapabilities {
    /** A stack plane of one level: its height, and which way its front (the side a part stands on) faces. */
    private record Plane(int y, boolean frontUp) {
    }

    /** A portal that makes a stack plane. */
    record PlanePortal(Portal portal, int y, boolean frontUp) {
    }

    private record Planes(long gameTime, List<Plane> planes) {
    }

    /** Server thread only: each level's stack planes, worked out again each tick they are asked for. */
    private static final Map<ServerLevel, Planes> PLANES = new WeakHashMap<>();

    private IPStackPlaneCapabilities() {
    }

    /**
     * The answer for a lookup of {@code capability} at {@code pos} with {@code context}, or {@link IPPortalCapabilities#PASS}
     * to leave it to NeoForge: {@code pos} is just behind a stack plane and asked on its face towards the plane's front.
     */
    public static @Nullable Object lookUp(final BlockCapability<?, ?> capability, final Level level, final BlockPos pos,
                                          final @Nullable Object context) {
        if (!(context instanceof final Direction side) || side.getAxis() != Direction.Axis.Y
            || !(level instanceof final ServerLevel serverLevel) || !isBehind(serverLevel, pos, side)
            || !IPPortalCapabilities.passesThroughPortals(capability)) {
            return IPPortalCapabilities.PASS;
        }
        return IPPortalCapabilities.throughOpening(capability, serverLevel, pos.relative(side), side.getOpposite());
    }

    /**
     * Whether the cell at {@code pos} lies just behind a stack plane of {@code level} with {@code side} its face towards
     * the plane's front, where a part may stand (a loaded cell there): NeoForge's cache then takes it as loaded.
     */
    public static boolean isBehindWithPart(final ServerLevel level, final BlockPos pos, final @Nullable Object context) {
        return context instanceof final Direction side && side.getAxis() == Direction.Axis.Y && isBehind(level, pos, side)
            && level.isLoaded(pos.relative(side));
    }

    /**
     * Whether the cell at {@code pos} lies just behind a stack plane of {@code level}, {@code side} facing its front.
     * Server and client.
     */
    static boolean isBehind(final Level level, final BlockPos pos, final Direction side) {
        for (final Plane plane : planes(level)) {
            if (plane.frontUp() ? side == Direction.UP && pos.getY() == plane.y() - 1
                : side == Direction.DOWN && pos.getY() == plane.y()) {
                return true;
            }
        }
        return false;
    }

    /**
     * A block at {@code pos} changed: on the layer against a stack plane's front, the parts across the plane facing it
     * are told ({@link IPPortalAcross#onFarChanged}), as a portal block tells them of the block beside it.
     */
    public static void onBlockChanged(final ServerLevel level, final BlockPos pos) {
        if (!IPPortalAcross.watchesAny()) {
            return;
        }
        for (final Plane plane : planes(level)) {
            if (pos.getY() == (plane.frontUp() ? plane.y() : plane.y() - 1)) {
                IPPortalAcross.onFarChanged(level, pos);
                return;
            }
        }
    }

    /**
     * Whether {@code pos} lies behind a stack plane of {@code level}, in the space no player sees (past the Nether's
     * roof under the overworld, or below the overworld's floor plane when the stack's bounds raise it). Server and client.
     */
    static boolean isHidden(final Level level, final BlockPos pos) {
        for (final Plane plane : planes(level)) {
            if (plane.frontUp() ? pos.getY() < plane.y() : pos.getY() >= plane.y()) {
                return true;
            }
        }
        return false;
    }

    private static List<Plane> planes(final Level level) {
        if (!(level instanceof final ServerLevel serverLevel)) {
            return compute(level); // the client: few lookups, from placements
        }
        return planes(serverLevel);
    }

    private static List<Plane> planes(final ServerLevel level) {
        if (!level.getServer().isSameThread()) {
            return compute(level); // a mod's lookup from a worker thread: the cache is the server thread's
        }
        final long now = level.getGameTime();
        final Planes cached = PLANES.get(level);
        if (cached != null && cached.gameTime() == now) {
            return cached.planes();
        }
        final List<Plane> planes = compute(level);
        PLANES.put(level, new Planes(now, planes));
        return planes;
    }

    private static List<Plane> compute(final Level level) {
        final List<Plane> planes = new ArrayList<>(2);
        for (final PlanePortal portal : planePortals(level)) {
            planes.add(new Plane(portal.y(), portal.frontUp()));
        }
        return List.copyOf(planes);
    }

    /**
     * The portals that make {@code level}'s stack planes: its teleportable dimension stack portals that lie level on a
     * block boundary. Worked out on every call: the per-tick cache holds no portals, which would keep its weakly held
     * level alive.
     */
    static List<PlanePortal> planePortals(final Level level) {
        final List<PlanePortal> found = new ArrayList<>(2);
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (!(portal instanceof VerticalConnectingPortal) || !portal.isTeleportable()) {
                continue;
            }
            final Direction front = IPPortalFaces.axisFacing(portal.getNormal());
            final double y = portal.getOriginPos().y;
            if (front == null || front.getAxis() != Direction.Axis.Y || Math.abs(y - Math.rint(y)) > IPPortalFaces.PLANE_EPSILON) {
                continue; // not a level plane on a block boundary: no block lies flush against it
            }
            found.add(new PlanePortal(portal, (int) Math.rint(y), front == Direction.UP));
        }
        return found;
    }
}
