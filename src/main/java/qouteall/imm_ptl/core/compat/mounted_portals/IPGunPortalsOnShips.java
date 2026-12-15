/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mounted_portals;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_integration.IPSableCompatHelper;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.q_misc_util.my_util.IntBox;

import java.lang.reflect.Field;

/**
 * Immersive Portal Gun's portals on ships (docs/lessons/api/portal-mods.md G7), for its own checks that read a hull's
 * plot: a gun portal keeps the wall box it was fired at ({@code CustomPortal.wallBox}, plot coordinates for a hull), and
 * its entity rides the ship in the world.
 */
public final class IPGunPortalsOnShips {
    private static final String CUSTOM_PORTAL = "tk.meowmc.portalgun.entities.CustomPortal";
    @Nullable
    private static Field wallBoxField;
    private static boolean wallBoxMissing;

    private IPGunPortalsOnShips() {
    }

    /**
     * Whether a gun portal mounted on the ship whose plot holds {@code wallArea} lies on that wall, facing
     * {@code wallFacing} in the plot: the gun's own test ({@code portalExistsInArea}), with the portal found where the ship
     * is and its facing taken back into the plot.
     */
    public static boolean existsOnShip(final Level level, final IntBox wallArea, final Direction wallFacing) {
        final AABB plotBox = wallArea.toRealNumberBox();
        final Vec3 centre = plotBox.getCenter();
        if (!IPSableCompatHelper.isPlotSpacePosition(centre.x, centre.z)) {
            return false;
        }
        final SubLevel ship = Sable.HELPER.getContaining(level, centre);
        if (ship == null || ship.isRemoved()) {
            return false;
        }
        final Pose3dc pose = ship.logicalPose();
        AABB worldBox = null;
        for (final double x : new double[]{plotBox.minX, plotBox.maxX}) {
            for (final double y : new double[]{plotBox.minY, plotBox.maxY}) {
                for (final double z : new double[]{plotBox.minZ, plotBox.maxZ}) {
                    final Vec3 corner = pose.transformPosition(new Vec3(x, y, z));
                    worldBox = worldBox == null ? new AABB(corner, corner) : worldBox.minmax(new AABB(corner, corner));
                }
            }
        }
        for (final Portal portal : level.getEntitiesOfClass(Portal.class, worldBox.inflate(1.0))) {
            if (!portal.getClass().getName().equals(CUSTOM_PORTAL)
                    || !ship.getUniqueId().equals(IPShipPortals.ownSideCarrier(portal))) {
                continue;
            }
            final Vec3 normal = pose.transformNormalInverse(portal.getNormal());
            final IntBox wallBox = wallBoxOf(portal);
            if (Direction.getNearest(normal.x, normal.y, normal.z) == wallFacing && wallBox != null
                    && IntBox.getIntersect(wallBox, wallArea) != null) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static IntBox wallBoxOf(final Portal portal) {
        if (wallBoxMissing) {
            return null;
        }
        try {
            if (wallBoxField == null) {
                wallBoxField = portal.getClass().getField("wallBox");
            }
            return wallBoxField.get(portal) instanceof final IntBox box ? box : null;
        } catch (final ReflectiveOperationException e) {
            wallBoxMissing = true;
            return null;
        }
    }
}
