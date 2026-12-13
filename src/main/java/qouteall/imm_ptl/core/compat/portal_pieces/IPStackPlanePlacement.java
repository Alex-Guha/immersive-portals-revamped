/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import qouteall.imm_ptl.core.portal.Portal;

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
    private static final Logger LOGGER = LogUtils.getLogger();

    private IPStackPlanePlacement() {
    }

    /**
     * Diagnostic: a placement into the space behind a stack plane that {@link #across} did not move, logged on
     * whichever side it happens with what was clicked and where the player was. No placement should land there (a
     * block put past the Nether's roof is lost to sight), so a line here shows a way past {@link #across} to look into.
     */
    public static void logIfHidden(final BlockPlaceContext context) {
        final Level level = context.getLevel();
        if (!IPStackPlaneCapabilities.isHidden(level, context.getClickedPos())) {
            return;
        }
        final Player player = context.getPlayer();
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
        for (final IPStackPlaneCapabilities.PlanePortal plane : IPStackPlaneCapabilities.planePortals(level)) {
            final Portal portal = plane.portal();
            final double depth = portal.getDistanceToPlane(centre);
            if (depth >= 0 || depth < -1 || Math.abs(portal.getScale() - 1) > 1.0e-4) {
                continue;
            }
            final Level far = portal.getDestWorld();
            final Vec3 out = portal.transformLocalVecNonScale(Vec3.atLowerCornerOf(face.getNormal()));
            final Direction farFace = IPPortalFaces.axisFacing(out);
            if (far == null || farFace == null) {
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
