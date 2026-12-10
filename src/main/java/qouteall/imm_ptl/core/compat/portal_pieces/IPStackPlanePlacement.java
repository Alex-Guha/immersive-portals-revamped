/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.portal.Portal;
import qouteall.imm_ptl.core.portal.global_portals.GlobalPortalStorage;
import qouteall.imm_ptl.core.portal.global_portals.VerticalConnectingPortal;

/**
 * A block placed against a face that lies on a dimension stack's floor or ceiling, clicked from the other side of the
 * plane (the top of the Nether block seen through the overworld's floor): it would go in the cell just behind the far
 * plane, outside that world's build height or hidden behind the plane, and fail or vanish. It goes where it is seen
 * instead, in the cell on the clicking side, against the plane, facing as it would against that face (a hopper clicked
 * onto the far block's top faces down into it). On both sides, so the client predicts the block where the server puts it.
 * Only the placement moves: the click itself reaches the far block (a click on a far chest still opens it), so the
 * client sends it as it is ({@code MixinMinecraft_B}), not moved onto this side as upstream did for every right-click.
 */
public final class IPStackPlanePlacement {
    private IPStackPlanePlacement() {
    }

    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    /**
     * Diagnostic: a placement into the space behind a stack plane that {@link #across} did not move (a block put past
     * the Nether's roof, seen once in game and not understood): logged on whichever side it happens, with where the
     * player was and what was clicked.
     */
    public static void logIfHidden(final BlockPlaceContext context) {
        final Level level = context.getLevel();
        if (!IPStackPlaneCapabilities.isHidden(level, context.getClickedPos())) {
            return;
        }
        final net.minecraft.world.entity.player.Player player = context.getPlayer();
        LOGGER.info("[IPStackPlace] {} places {} behind the stack plane at {} {} (clicked {} face {} at {}); player in {} eye {}",
            level.isClientSide() ? "client" : "server", context.getItemInHand().getItem(), level.dimension().location(),
            context.getClickedPos().toShortString(), BlockPos.containing(context.getClickLocation()).toShortString(), context.getClickedFace(),
            context.getClickLocation(), player == null ? "-" : player.level().dimension().location(),
            player == null ? "-" : player.getEyePosition());
    }

    /** The same placement on the side of the plane it is seen from, or null when {@code context} places nowhere special. */
    public static @Nullable BlockPlaceContext across(final BlockPlaceContext context) {
        final Level level = context.getLevel();
        final Direction face = context.getClickedFace();
        final BlockPos cell = context.getClickedPos();
        if (face.getAxis() != Direction.Axis.Y || !IPStackPlaneCapabilities.isBehind(level, cell, face.getOpposite())) {
            return null;
        }
        final Vec3 centre = Vec3.atCenterOf(cell);
        for (final Portal portal : GlobalPortalStorage.getGlobalPortals(level)) {
            if (!(portal instanceof VerticalConnectingPortal) || !portal.isTeleportable()) {
                continue;
            }
            final double depth = portal.getDistanceToPlane(centre);
            if (depth >= 0 || depth < -1 || Math.abs(portal.getScale() - 1) > 1.0e-4) {
                continue;
            }
            final Level far = portal.getDestWorld();
            final Vec3 out = portal.transformLocalVecNonScale(Vec3.atLowerCornerOf(face.getNormal()));
            final Direction farFace = Direction.getNearest(out.x, out.y, out.z);
            if (far == null || Vec3.atLowerCornerOf(farFace.getNormal()).dot(out) < 1 - IPPortalFaces.PLANE_EPSILON) {
                return null; // rotated off the block grid
            }
            final BlockPos target = BlockPos.containing(portal.transformPoint(centre));
            if (far.isOutsideBuildHeight(target)) {
                return null;
            }
            final BlockHitResult hit = new BlockHitResult(portal.transformPoint(context.getClickLocation()), farFace, target, false);
            final BlockPlaceContext moved = new BlockPlaceContext(far, context.getPlayer(), context.getHand(), context.getItemInHand(), hit);
            // clicked on the target cell itself: it takes the block when it is free, as the face it was clicked on
            return moved.getClickedPos().equals(target) ? moved : null;
        }
        return null;
    }
}
