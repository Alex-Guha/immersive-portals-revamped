/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.IPPortalReach;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.List;
import java.util.OptionalDouble;

/**
 * Ranges through portals, for things that reach a given distance through anything (wireless links, receivers,
 * range-limited networks): the shortest path between two points straight or through one portal. The path goes from
 * the first point to the portal (to the point of its area nearest the straight line through it), then on from the
 * matching point on the far side; the first point must be in front of the portal and the second in front of its exit.
 * Mirrors do not count. Points on ships count where the ship is in its world. Server only.
 */
public final class IPPortalReachAPI {
    private IPPortalReachAPI() {
    }

    /**
     * @return the shortest distance from {@code a} in {@code levelA} to {@code b} in {@code levelB} (in a straight line in one
     * level, or through one portal), when it is at most {@code max}; empty otherwise
     */
    public static OptionalDouble distance(final ServerLevel levelA, final Vec3 a, final Level levelB, final Vec3 b, final double max) {
        return IPPortalReach.distance(levelA, IPPortalReach.inWorld(levelA, a), levelB, IPPortalReach.inWorld(levelB, b), max);
    }

    /**
     * @return the portals within {@code max} of {@code pos} in {@code level} that it is in front of, leading into {@code to}
     * ({@code null}: anywhere): the networks of other dimensions a mod keeping one network per dimension must look into
     */
    public static List<Portal> portalsWithin(final ServerLevel level, final Vec3 pos, final double max,
                                             @Nullable final ResourceKey<Level> to) {
        return IPPortalReach.portalsNear(level, IPPortalReach.inWorld(level, pos), max, to);
    }
}
