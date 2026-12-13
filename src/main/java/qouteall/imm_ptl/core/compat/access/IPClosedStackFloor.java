/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.access;

import iprevamped.api.PortalAccessTarget;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

import java.util.Map;
import java.util.WeakHashMap;

/**
 * A dimension stack's floor closed for an entity is solid for it: a closed floor does not take or collide with the
 * entity ({@link IPPortalAccess#allows}), so without this it would fall into the void under the world. After each move
 * ({@code MixinEntity_ClosedStackFloor}) an entity below the floor's plane is put back on it, its fall stopped, as on
 * ground; the server counts that as ground for its floating check ({@code MixinServerGamePacketListener_ClosedStackFloor}).
 * Players are judged by their closed set (the local player's on the client); other entities on the server by the query,
 * asked only while they are on or below the plane; and anything whose crossing was refused at the crossing itself (a
 * travel event, {@link IPPortalAccess#floorRefusal}). The void's damage starts 64 blocks lower, so nobody standing here
 * is hurt. A player is told why once as they land on it, not again while they stay on it. A closed ceiling holds the
 * same way from below: an entity rising into it stops with its head at the plane ({@link #underCeiling}).
 */
public final class IPClosedStackFloor {
    /** How close above the plane [blocks] counts as standing on it, and under a ceiling's as touching it. */
    private static final double ON_PLANE = 0.05;
    /** How far above the world's bottom [blocks] the floor is looked for at all; higher up, a move costs nothing more. */
    private static final double FLOOR_REACH = 1.0;
    /** How long [ticks] off a closed floor counts as having left it: landing again tells again. */
    private static final int LEFT_TICKS = 40;
    /** Server thread only: the last tick each entity was held by a closed floor. */
    private static final Map<Entity, Integer> LAST_HELD = new WeakHashMap<>();

    private IPClosedStackFloor() {
    }

    /** After {@code entity} moved. Cheap unless it is at its world's bottom or the top of its logical height. */
    public static void afterMove(final Entity entity) {
        final Level level = entity.level();
        if (entity.isPassenger()) {
            return;
        }
        // a stack's ceiling is at the top of its dimension's logical height (VerticalConnectingPortal.connect): the
        // Nether's at y 128, under its build height's top
        if (entity.getY() + entity.getBbHeight() > level.getMinBuildHeight() + level.dimensionType().logicalHeight() - 1.0) {
            underCeiling(entity, level);
            return;
        }
        final Portal floor = floorUnder(entity, level);
        if (floor == null) {
            return;
        }
        final Component closed = closedFor(entity, floor);
        if (closed == null) {
            return;
        }
        final double plane = floor.getOriginPos().y;
        if (entity.getY() < plane) {
            entity.setPos(entity.getX(), plane, entity.getZ());
            final Vec3 motion = entity.getDeltaMovement();
            if (motion.y < 0.0) {
                entity.setDeltaMovement(motion.x, 0.0, motion.z);
            }
            entity.setOnGround(true);
            entity.resetFallDistance();
        }
        if (!level.isClientSide()) {
            final Integer last = LAST_HELD.put(entity, entity.tickCount);
            if (last == null || !IPPortalAccess.within(entity.tickCount - last, LEFT_TICKS)) {
                IPPortalAccessMessages.tellAt(entity, floor, closed);
            }
        }
    }

    /**
     * A closed ceiling is as solid as a closed floor: an entity it is closed for stops under it (its head at the plane),
     * and a player is told once. Without it the ceiling is simply not there for them, and they fly on into the space above
     * the world's top in their own dimension.
     */
    private static void underCeiling(final Entity entity, final Level level) {
        final Portal ceiling = VerticalConnectingPortal.getConnectingPortal(level, VerticalConnectingPortal.ConnectorType.ceil);
        if (ceiling == null || ceiling.getDestDim() == null) {
            return;
        }
        final double plane = ceiling.getOriginPos().y;
        final double top = entity.getY() + entity.getBbHeight();
        if (top <= plane - ON_PLANE) {
            return;
        }
        final Component closed = closedFor(entity, ceiling);
        if (closed == null) {
            return;
        }
        if (top > plane) {
            entity.setPos(entity.getX(), plane - entity.getBbHeight(), entity.getZ());
            final Vec3 motion = entity.getDeltaMovement();
            if (motion.y > 0.0) {
                entity.setDeltaMovement(motion.x, 0.0, motion.z);
            }
        }
        if (!level.isClientSide()) {
            final Integer last = LAST_HELD.put(entity, entity.tickCount);
            if (last == null || !IPPortalAccess.within(entity.tickCount - last, LEFT_TICKS)) {
                IPPortalAccessMessages.tellAt(entity, ceiling, closed);
            }
        }
    }

    /**
     * Whether {@code entity} stands on a closed floor: for the server's floating check, which runs after the move has
     * put it back on the plane ({@link #afterMove}).
     */
    public static boolean isOnClosedFloor(final Entity entity) {
        final Portal floor = floorUnder(entity, entity.level());
        return floor != null && closedFor(entity, floor) != null;
    }

    /**
     * The connected floor of {@code level}'s dimension stack when {@code entity} is on its plane (within
     * {@link #ON_PLANE} above it) or under it, else null.
     */
    @Nullable
    private static Portal floorUnder(final Entity entity, final Level level) {
        if (entity.getY() >= level.getMinBuildHeight() + FLOOR_REACH) {
            return null;
        }
        final Portal floor = VerticalConnectingPortal.getConnectingPortal(level, VerticalConnectingPortal.ConnectorType.floor);
        if (floor == null || floor.getDestDim() == null || entity.getY() >= floor.getOriginPos().y + ON_PLANE) {
            return null;
        }
        return floor;
    }

    /** Why {@code side} (a floor or ceiling) is closed for {@code entity}: our rules, else a refusal at its crossing. */
    @Nullable
    private static Component closedFor(final Entity entity, final Portal side) {
        final Component closed = entity instanceof Player ? IPPortalAccessRules.closedBySet(entity, side)
            : entity.level().isClientSide() ? null : IPPortalAccessRules.query(entity, PortalAccessTarget.of(side));
        if (closed != null) {
            return closed;
        }
        return IPPortalAccess.floorRefusal(entity, side);
    }
}
