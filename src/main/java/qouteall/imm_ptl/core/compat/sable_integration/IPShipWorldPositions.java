/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import dev.ryanhcode.sable.Sable;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A point on a ship (its plot position) in its world, as Sable places it; a point in the world as it is. Sable only. */
public final class IPShipWorldPositions {
    private IPShipWorldPositions() {
    }

    public static Vec3 inWorld(final Level level, final Vec3 point) {
        return Sable.HELPER.projectOutOfSubLevel(level, point);
    }
}
