/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package iprevamped.api;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.compat.sable_integration.IPPortalRays;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.List;
import java.util.function.Predicate;

/**
 * Rays through portals, for machines that look along a line (sensors, lasers, probes). {@code Level.clip} stops at
 * nothing: a portal is an entity, so a ray into one goes on through the world behind it. These follow it into the
 * destination, on the server and the client.
 * <ul>
 * <li>Through up to 4 portals; portals of another scale than 1, and mirrors, are passed as {@code Level.clip} would.</li>
 * <li>A ray from a block of a straddling ship that is past the portal plane (the ship's far half) starts in the
 * destination, where that block is.</li>
 * <li>Ships straddling a portal are hit where they are seen: a ray in the destination hits a ship's far half, and never
 * the hidden part of a ship in its own world.</li>
 * <li>On a client, the ray ends at a portal whose destination the client has not loaded.</li>
 * </ul>
 * Hits are placed on the ray's straight line in its own world, as if the portals were not there, so a distance read
 * off them is the length of the path. The blocks they name are in {@link Trace#level()}.
 */
public final class IPPortalRayAPI {
    private IPPortalRayAPI() {
    }

    /**
     * One straight part of a ray, in {@code level}'s world positions. A record mods read and never construct.
     *
     * @param exit       the portal it ends in, null for the last leg
     * @param fromSource maps the ray's own world into this leg's world (the portals before this leg, chained)
     */
    public record Leg(Level level, Vec3 from, Vec3 to, @Nullable Portal exit, PortalMap fromSource) {
    }

    /**
     * A ray through portals. A record mods read and never construct.
     *
     * @param legs    the ray's legs, the first in its own world (or, for a ray from a far half, in its destination)
     * @param level   the level holding the block hit: look {@code block.getBlockPos()} up here, never in your own level
     * @param block   the block hit or a miss at the ray's end, its location on the ray's straight line in its own world
     * @param entity  the entity hit, located likewise at the centre of its box, or null
     * @param closest whichever of {@code block} and {@code entity} is nearer
     */
    public record Trace(List<Leg> legs, Level level, BlockHitResult block, @Nullable EntityHitResult entity, HitResult closest) {
    }

    /**
     * Casts from {@code start} to {@code end} in {@code level}, through portals.
     *
     * @param start    a position in {@code level}: a plot position for a block on a ship, as for {@code Level.clip}
     * @param entities which entities stop the ray, or null to look at blocks only
     */
    public static Trace clip(final Level level, final Vec3 start, final Vec3 end, final ClipContext.Block blocks,
                             final ClipContext.Fluid fluids, @Nullable final Predicate<Entity> entities) {
        return IPPortalRays.clip(level, start, end, blocks, fluids, entities);
    }

    /**
     * For a mod that has already cast its ray in {@code level} its own way: continues it through the first portal before
     * {@code hit}, starts it in the destination when it starts on a far half, or moves its hit to a far half that is
     * nearer.
     *
     * @param hit your nearest hit along {@code start -> end}, as your own cast found it (null or a miss for none)
     * @return the ray as {@link #clip} gives it, or null when none of that applies and your own hits stand
     */
    @Nullable
    public static Trace continueThrough(final Level level, final Vec3 start, final Vec3 end, @Nullable final HitResult hit,
                                        final ClipContext.Block blocks, final ClipContext.Fluid fluids,
                                        @Nullable final Predicate<Entity> entities) {
        return IPPortalRays.continueThrough(level, start, end, hit, blocks, fluids, entities);
    }
}
