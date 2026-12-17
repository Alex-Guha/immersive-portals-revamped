/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.collision;

import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.portal.Portal;

import java.util.ArrayList;
import java.util.List;

/**
 * The server's check of a player's move for new collisions ({@code ServerGamePacketListenerImpl
 * .isPlayerCollidingWithAnythingNew}, which IP makes portal-aware) with the portals the move goes into, not only those on
 * the player's collision list. The server drops a portal from that list once the player's eye is past its plane, which
 * for a fast fall into a floor portal comes before the client's crossing does, and the move's box behind the plane then
 * met the floor the portal lies on: the server pulled the player back above it, and a crossing that arrived before the
 * client had answered was refused ("has awaiting teleport"), leaving the player in the floor. Which portals count is
 * {@link IPMovePortals}'s answer for the move: the part of the box behind them is not in this world.
 */
public final class IPMoveCheckPortals {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Log lines left for moves still refused beside a portal (a diagnostic, for in-game tests). */
    private static int logBudget = 200;

    private IPMoveCheckPortals() {
    }

    /**
     * Whether the move from {@code oldBox} to {@code newBox} meets something new once cut at the portals it goes into,
     * as IP's check (collisions of the cut new box that the cut old box does not touch).
     */
    public static boolean collidesNewAcrossPortals(final ServerPlayer player, final Level level, final AABB oldBox, final AABB newBox) {
        final List<Portal> portals = new ArrayList<>(IPMovePortals.forMoveBetween(player, oldBox, newBox));
        portals.removeIf(portal -> !portal.getHasCrossPortalCollision());
        if (portals.isEmpty()) {
            return true;
        }
        AABB cutNew = newBox;
        AABB cutOld = oldBox;
        for (final Portal portal : portals) {
            cutNew = cutNew == null ? null : portal.getPortalShape().transformEntityActiveCollisionBox(portal, cutNew, player);
            cutOld = cutOld == null ? null : portal.getPortalShape().transformEntityActiveCollisionBox(portal, cutOld, player);
        }
        if (cutNew == null) {
            return false;
        }
        final VoxelShape oldShape = cutOld == null ? Shapes.empty() : Shapes.create(cutOld.deflate(1.0E-5F));
        for (final VoxelShape shape : level.getCollisions(player, cutNew.deflate(1.0E-5F))) {
            if (!Shapes.joinIsNotEmpty(shape, oldShape, BooleanOp.AND)) {
                if (logBudget > 0) {
                    logBudget--;
                    LOGGER.info("[IPMoveCheck] {} moving {} -> {} still meets {} beside {}", player.getName().getString(),
                            fmt(oldBox.getCenter()), fmt(newBox.getCenter()), shape.bounds(), portals);
                }
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static String fmt(final Vec3 v) {
        return String.format(java.util.Locale.ROOT, "(%.3f, %.3f, %.3f)", v.x, v.y, v.z);
    }
}
