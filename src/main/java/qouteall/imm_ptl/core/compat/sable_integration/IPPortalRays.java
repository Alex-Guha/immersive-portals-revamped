/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.sable_integration;

import iprevamped.api.IPPortalRayAPI;
import iprevamped.api.PortalMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Mirror;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.PortalUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Rays through portals, behind {@code iprevamped.api.IPPortalRayAPI} and used by our own lasers
 * ({@code MixinLaserBehaviour_Portals}). A ray is cast leg by leg: in each leg's level its blocks, the far halves of
 * ships straddling into that level ({@link IPPortalRayShips#farHalfHit}) and its entities; at the first visible,
 * unscaled portal before the nearest hit it goes on in the portal's destination, {@value #NUDGE} past the plane, through
 * up to {@value #MAX_PORTALS} portals. A ray starting on the far half of a straddling ship starts in the destination.
 * Hits are placed on the ray's unfolded straight line in its own world, so distances read off them are path lengths.
 * Works without Sable (no ships then).
 */
public final class IPPortalRays {
    /** Portals a ray goes through at most. */
    public static final int MAX_PORTALS = 4;
    /** How far [blocks] past a portal's plane a ray starts again in the destination. */
    private static final double NUDGE = 0.001;
    private static final boolean SABLE = ModList.get().isLoaded("sable");

    private IPPortalRays() {
    }

    /** Where a ray starts: its level, start and direction there, and the map from the ray's own world into it. */
    record Start(Level level, Vec3 from, Vec3 direction, PortalMap fromSource) {
    }

    /** The hits of one leg, distances from the leg's start. {@code blockLevel} holds the block (a far half's own level). */
    private record LegHits(BlockHitResult block, double blockDistance, Level blockLevel, @Nullable EntityHitResult entity,
                           double entityDistance) {
        double nearest() {
            return Math.min(this.blockDistance, this.entityDistance);
        }
    }

    /** Casts {@code start} to {@code end} in {@code level} (plot positions on a ship allowed), through portals. */
    public static IPPortalRayAPI.Trace clip(final Level level, final Vec3 start, final Vec3 end, final ClipContext.Block blocks,
                                            final ClipContext.Fluid fluids, @Nullable final Predicate<Entity> entities) {
        final Vec3 from = projectOut(level, start);
        final Vec3 to = projectOut(level, end);
        final double length = from.distanceTo(to);
        final Vec3 direction = length < 1.0e-6 ? new Vec3(0.0, 0.0, 1.0) : to.subtract(from).scale(1.0 / length);
        final Start shifted = SABLE ? IPPortalRayShips.farHalfStart(level, start, from, direction) : null;
        if (shifted != null) {
            return walk(from, direction, length, shifted, null, blocks, fluids, entities);
        }
        final LegHits first = castLeg(level, start, end, from, direction, length, blocks, fluids, entities);
        return walk(from, direction, length, new Start(level, from, direction, PortalMap.IDENTITY), first, blocks, fluids, entities);
    }

    /**
     * Continues a ray a mod already cast ({@code start} to {@code end} in {@code level}, its nearest hit {@code hit} as
     * the mod found it there) through the first portal before its hit, or into the destination when it starts on a far
     * half, and onto a far half nearer than its hit.
     *
     * @return the ray through the portals, or null when none of that happens and the mod's own hits stand
     */
    @Nullable
    public static IPPortalRayAPI.Trace continueThrough(final Level level, final Vec3 start, final Vec3 end, @Nullable final HitResult hit,
                                                       final ClipContext.Block blocks, final ClipContext.Fluid fluids,
                                                       @Nullable final Predicate<Entity> entities) {
        final Vec3 from = projectOut(level, start);
        final Vec3 to = projectOut(level, end);
        final double length = from.distanceTo(to);
        if (length < 1.0e-6) {
            return null;
        }
        final Vec3 direction = to.subtract(from).scale(1.0 / length);
        final Start shifted = SABLE ? IPPortalRayShips.farHalfStart(level, start, from, direction) : null;
        if (shifted != null) {
            return walk(from, direction, length, shifted, null, blocks, fluids, entities);
        }
        final double hitDistance = hit == null || hit.getType() == HitResult.Type.MISS
                ? length
                : Math.min(length, from.distanceTo(projectOut(level, hit.getLocation())));
        final IPPortalRayShips.FarHit far = SABLE
                ? IPPortalRayShips.farHalfHit(level, from, from.add(direction.scale(hitDistance)), blocks, fluids) : null;
        final double nearest = far != null && far.distance() < hitDistance ? far.distance() : hitDistance;
        if (nearestPortal(level, from, direction, nearest) == null && (far == null || far.distance() >= hitDistance)) {
            return null;
        }
        // the mod's own hits, or the far half where it is nearer; the walk finds the portal again
        final LegHits first = far != null && far.distance() < hitDistance
                ? new LegHits(far.hit(), far.distance(), far.level(), null, Double.MAX_VALUE)
                : new LegHits(BlockHitResult.miss(from.add(direction.scale(hitDistance)), Direction.getNearest(direction),
                BlockPos.containing(from.add(direction.scale(hitDistance)))), hitDistance, level, null, Double.MAX_VALUE);
        return walk(from, direction, length, new Start(level, from, direction, PortalMap.IDENTITY), first, blocks, fluids, entities);
    }

    /**
     * Follows the ray from {@code start} through portals.
     *
     * @param origin    the ray's start in its own world, for the unfolded hits
     * @param firstHits the first leg's hits when already cast, else null
     */
    private static IPPortalRayAPI.Trace walk(final Vec3 origin, final Vec3 direction, final double length, final Start start,
                                             @Nullable LegHits firstHits, final ClipContext.Block blocks,
                                             final ClipContext.Fluid fluids, @Nullable final Predicate<Entity> entities) {
        final List<IPPortalRayAPI.Leg> legs = new ArrayList<>();
        Level current = start.level();
        Vec3 legFrom = start.from();
        Vec3 legDirection = start.direction();
        PortalMap fromSource = start.fromSource();
        double travelled = 0.0;
        while (true) {
            final double rest = length - travelled;
            final LegHits hits = firstHits != null ? firstHits
                    : castLeg(current, legFrom, legFrom.add(legDirection.scale(rest)), legFrom, legDirection, rest, blocks, fluids, entities);
            firstHits = null;
            final PortalHit portal = nearestPortal(current, legFrom, legDirection, hits.nearest());
            if (portal == null) {
                final double nearest = hits.nearest();
                legs.add(new IPPortalRayAPI.Leg(current, legFrom, legFrom.add(legDirection.scale(nearest)), null, fromSource));
                final BlockHitResult block = hits.block();
                final Vec3 blockAt = origin.add(direction.scale(travelled + hits.blockDistance()));
                final BlockHitResult unfoldedBlock = block.getType() == HitResult.Type.MISS
                        ? BlockHitResult.miss(blockAt, block.getDirection(), block.getBlockPos())
                        : new BlockHitResult(blockAt, block.getDirection(), block.getBlockPos(), block.isInside());
                final EntityHitResult unfoldedEntity = hits.entity() == null
                        ? null
                        : new EntityHitResult(hits.entity().getEntity(), origin.add(direction.scale(travelled + hits.entityDistance())));
                final HitResult closest = unfoldedEntity != null && hits.entityDistance() < hits.blockDistance() ? unfoldedEntity : unfoldedBlock;
                return new IPPortalRayAPI.Trace(List.copyOf(legs), hits.blockLevel(), unfoldedBlock, unfoldedEntity, closest);
            }
            final Portal through = portal.portal();
            final Vec3 at = portal.at();
            legs.add(new IPPortalRayAPI.Leg(current, legFrom, at, through, fromSource));
            travelled += legFrom.distanceTo(at);
            final Level next = destination(current, through);
            if (next == null || length - travelled <= NUDGE || legs.size() > MAX_PORTALS) {
                // the far side is not loaded here (a client far from it), or the ray ends at the portal
                final Vec3 unfolded = origin.add(direction.scale(length));
                final BlockHitResult miss = BlockHitResult.miss(unfolded, Direction.getNearest(direction), BlockPos.containing(unfolded));
                return new IPPortalRayAPI.Trace(List.copyOf(legs), current, miss, null, miss);
            }
            fromSource = fromSource.then(PortalMap.of(through));
            legDirection = through.transformLocalVecNonScale(legDirection).normalize();
            legFrom = through.transformPoint(at).add(legDirection.scale(NUDGE));
            current = next;
        }
    }

    /**
     * Casts one leg in {@code level}: blocks along {@code rayFrom -> rayTo} (as given: plot positions cast as Sable does),
     * far halves of ships straddling into {@code level} up to the block hit, then entities up to the nearer of both.
     */
    private static LegHits castLeg(final Level level, final Vec3 rayFrom, final Vec3 rayTo, final Vec3 from, final Vec3 direction,
                                   final double rest, final ClipContext.Block blocks, final ClipContext.Fluid fluids,
                                   @Nullable final Predicate<Entity> entities) {
        BlockHitResult block = level.clip(new ClipContext(rayFrom, rayTo, blocks, fluids, CollisionContext.empty()));
        double blockDistance = block.getType() == HitResult.Type.MISS
                ? rest
                : Math.min(rest, from.distanceTo(projectOut(level, block.getLocation())));
        Level blockLevel = level;
        if (SABLE) {
            final IPPortalRayShips.FarHit far = IPPortalRayShips.farHalfHit(level, from, from.add(direction.scale(blockDistance)), blocks, fluids);
            if (far != null && far.distance() < blockDistance) {
                block = far.hit();
                blockDistance = far.distance();
                blockLevel = far.level();
            }
        }
        final EntityHitResult entity = entities == null ? null : entityHit(level, from, from.add(direction.scale(blockDistance)), entities);
        final double entityDistance = entity == null ? Double.MAX_VALUE : from.distanceTo(entity.getLocation());
        return new LegHits(block, blockDistance, blockLevel, entity, entityDistance);
    }

    private record PortalHit(Portal portal, Vec3 at) {
    }

    /**
     * The nearest visible, unscaled portal the ray from {@code from} meets within {@code distance} (and a little). Not a
     * mirror: a reflection is no turn, so neither the hits' places on the ray's straight line nor a {@link PortalMap} could
     * say where the ray went; it is passed as {@code Level.clip} would, as without our mod.
     */
    @Nullable
    private static PortalHit nearestPortal(final Level level, final Vec3 from, final Vec3 direction, final double distance) {
        // a little past the hit: a portal on a block's face counts (as in IP's own portal-aware raytrace)
        final Vec3 to = from.add(direction.scale(distance + 1.0e-4));
        return PortalUtils.raytracePortals(level, from, to, true, portal -> portal.isVisible() && !(portal instanceof Mirror)
                && Math.abs(portal.getScale() - 1.0) < 1.0e-9)
                .map(pair -> new PortalHit(pair.getFirst(), pair.getSecond().hitPos()))
                .orElse(null);
    }

    /** @return the level {@code dimension} names on {@code level}'s side; on a client only one IP has loaded */
    @Nullable
    static Level levelOf(final Level level, final net.minecraft.resources.ResourceKey<Level> dimension) {
        if (level.isClientSide()) {
            return IPPortalRaysClient.optionalWorld(dimension);
        }
        return level instanceof final ServerLevel serverLevel ? serverLevel.getServer().getLevel(dimension) : null;
    }

    @Nullable
    private static Level destination(final Level level, final Portal portal) {
        return levelOf(level, portal.getDestDim());
    }

    private static Vec3 projectOut(final Level level, final Vec3 point) {
        return SABLE ? IPPortalRayShips.projectOut(level, point) : point;
    }

    /** As Simulated's lasers: the first matching entity along the ray, placed at the centre of its box. */
    @Nullable
    private static EntityHitResult entityHit(final Level level, final Vec3 from, final Vec3 to, final Predicate<Entity> entities) {
        final AABB box = new AABB(from, from).inflate(0.5f).expandTowards(to.subtract(from));
        final EntityHitResult hit = ProjectileUtil.getEntityHitResult(level, null, from, to, box, entities, 0.1f);
        return hit == null ? null : new EntityHitResult(hit.getEntity(), hit.getEntity().getBoundingBox().getCenter());
    }
}
