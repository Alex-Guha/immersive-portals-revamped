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

import java.util.Map;
import java.util.WeakHashMap;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

/**
 * A dimension stack's floor closed for an entity is solid for it: a closed floor does not take or collide with the
 * entity ({@link IPPortalAccess#allows}), so without this it would fall into the void under the world. After each move
 * ({@code MixinEntity_ClosedStackFloor}) an entity below the floor's plane is put back on it, its fall stopped, as on
 * ground; the server counts that as ground for its floating check ({@code MixinServerGamePacketListener_ClosedStackFloor}).
 * Players are judged by their closed set (the local player's on the client); other entities on the server by the query,
 * asked only while they are on or below the plane; and anything whose crossing was refused at the crossing itself (a
 * travel event, {@link IPPortalAccess#floorRefusal}). The void's damage starts 64 blocks lower, so nobody standing here
 * is hurt. A player is told why once as they land on it, not again while they stay on it.
 */
public final class IPClosedStackFloor {
    /** How close above the plane [blocks] counts as standing on it. */
    private static final double ON_PLANE = 0.05;
    /** How long [ticks] off a closed floor counts as having left it: landing again tells again. */
    private static final int LEFT_TICKS = 40;
    /** Server thread only: the last tick each entity was held by a closed floor. */
    private static final Map<Entity, Integer> LAST_HELD = new WeakHashMap<>();

    private IPClosedStackFloor() {
    }

    /** After {@code entity} moved. Cheap unless it is below its world's bottom. */
    public static void afterMove(final Entity entity) {
        final Level level = entity.level();
        if (entity.getY() >= level.getMinBuildHeight() + 1.0 || entity.isPassenger()) {
            return;
        }
        final Portal floor = VerticalConnectingPortal.getConnectingPortal(level, VerticalConnectingPortal.ConnectorType.floor);
        if (floor == null || floor.getDestDim() == null) {
            return;
        }
        final double plane = floor.getOriginPos().y;
        if (entity.getY() >= plane + ON_PLANE) {
            return;
        }
        final Component closed = closedFor(entity, floor);
        if (closed == null) {
            return;
        }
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
            if (last == null || entity.tickCount - last < 0 || entity.tickCount - last > LEFT_TICKS) {
                IPPortalAccess.tellAt(entity, floor, closed);
            }
        }
    }

    /** Whether {@code entity} stands on a closed floor: for the server's floating check. */
    public static boolean isOnClosedFloor(final Entity entity) {
        final Level level = entity.level();
        if (entity.getY() > level.getMinBuildHeight() + 1.0) {
            return false;
        }
        final Portal floor = VerticalConnectingPortal.getConnectingPortal(level, VerticalConnectingPortal.ConnectorType.floor);
        return floor != null && floor.getDestDim() != null && Math.abs(entity.getY() - floor.getOriginPos().y) < 0.1
            && closedFor(entity, floor) != null;
    }

    @Nullable
    private static Component closedFor(final Entity entity, final Portal floor) {
        final Component closed = entity instanceof Player ? IPPortalAccessRules.closedBySet(entity, floor)
            : entity.level().isClientSide() ? null : IPPortalAccessRules.query(entity, PortalAccessTarget.of(floor));
        return closed != null ? closed : IPPortalAccess.floorRefusal(entity, floor);
    }
}
