/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import dev.letitwalk.content.WalkerCoreBlockEntity;
import dev.letitwalk.walker.LegRuntime;
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import qouteall.imm_ptl.core.compat.IPPortalLookup;
import qouteall.imm_ptl.core.compat.IPRevampedIds;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;
import qouteall.imm_ptl.core.compat.mounted_portals.IPShipPortalAnchors;
import qouteall.imm_ptl.core.portal.Portal;

/**
 * Let It Walk's terrain sensing at portals (server).
 * <p>
 * A walker finds footholds, checks its knees' path and looks for walls to climb by reading its own level at world
 * positions. Past a portal it walks into, the ground its legs will stand on, and that its far half collides with, is
 * the destination's; its own level there holds whatever is behind the portal (often the rock a nether portal is set in),
 * so it refused every step through. So while a walker ticks ({@link #begin}), the space past each portal it straddles
 * ({@link IPStraddle#farSidesOf}) or stands in front of, within the opening, is read in that portal's destination
 * ({@link IPPortalTerrain}).
 */
public final class IPWalkerTerrain {
    /** How far [blocks] past a portal a walker in front of it looks into its destination. */
    private static final double APPROACH_DEPTH = 32.0;
    /** How far [blocks] around a walker's ships a portal counts as one it walks into. */
    private static final double APPROACH_REACH = 4.0;
    /** Test switch: walkers read only their own level, as Let It Walk alone does. */
    private static final boolean DISABLED = IPRevampedIds.flag("debug.noWalkerTerrain");

    private IPWalkerTerrain() {
    }

    /** The walker {@code core} on {@code hull} starts its tick: its probes read past the portals it walks into. */
    public static void begin(final WalkerCoreBlockEntity core, final ServerSubLevel hull) {
        IPPortalTerrain.end(null);
        if (DISABLED || !IPStraddle.isAvailable() || !(core.getLevel() instanceof ServerLevel level)) {
            return;
        }
        final ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return;
        }
        final List<SubLevel> ships = new ArrayList<>();
        ships.add(hull);
        for (final LegRuntime leg : core.legs) {
            for (final UUID id : leg.built.segments) {
                final SubLevel segment = container.getSubLevel(id);
                if (segment != null && !segment.isRemoved()) {
                    ships.add(segment);
                }
            }
        }
        final List<IPPortalTerrain.Side> sides = new ArrayList<>();
        AABB around = null;
        for (final SubLevel ship : ships) {
            for (final IPStraddle.FarSide far : IPStraddle.farSidesOf(ship)) {
                sides.add(IPPortalTerrain.Side.of(far));
            }
            final BoundingBox3dc b = ship.boundingBox();
            final AABB box = new AABB(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ());
            around = around == null ? box : around.minmax(box);
        }
        // a portal also straddled is listed twice: harmless, the first side holding a point answers
        final Vec3 centre = hull.logicalPose().transformPosition(Vec3.atCenterOf(core.getBlockPos()));
        for (final Portal portal : IPPortalLookup.touching(level, around.inflate(APPROACH_REACH), IPWalkerTerrain::walkable)) {
            final Level dest = portal.isInFrontOfPortal(centre) ? portal.getDestinationWorld() : null;
            if (dest == null) {
                continue;
            }
            sides.add(new IPPortalTerrain.Side(dest, IPPhysicsStaffPortals.mapOf(portal), portal.getOriginPos(), portal.getNormal().scale(-1.0),
                portal.getAxisW(), portal.getWidth() / 2.0, portal.getAxisH(), portal.getHeight() / 2.0, APPROACH_DEPTH));
        }
        IPPortalTerrain.begin(sides);
    }

    /** The walker's tick is over. */
    public static void end() {
        IPPortalTerrain.end(null);
    }

    /** A portal a ship could straddle into another world: as the crossings take, unscaled, a mirror excepted. */
    private static boolean walkable(final Portal portal) {
        return portal.getTeleportable() && portal.getDestDim() != null && IPPhysicsStaffPortals.isMappable(portal)
            && Math.abs(portal.getScale() - 1.0) <= 1.0e-4 && !IPShipPortalAnchors.isShipMounted(portal);
    }
}
