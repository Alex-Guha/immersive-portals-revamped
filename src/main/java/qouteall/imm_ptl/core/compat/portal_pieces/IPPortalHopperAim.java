/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.portal_pieces;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import qouteall.imm_ptl.core.IPGlobal;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;

/**
 * Placing a hopper or dropper facing into a portal block ({@link IPPortalCapabilities}). A portal block has no outline
 * while its portal stands, so the crosshair passes into the portal and a hopper could never be clicked onto one. With a
 * hopper or dropper in hand (and {@link IPGlobal#hoppersThroughPortals} on) the crosshair stops at the portal block
 * instead, its outline is drawn, and a click places the hopper in front of it facing in, as against any block; a
 * dropper placed so faces into the portal too, not back at the player. Hitting the portal block never breaks it.
 * <p>
 * The same at a portal laid flush on a block ({@link IPWallPortalCapabilities}): with a hopper or dropper in hand the
 * crosshair stops at the block the portal lies on instead of passing into the portal ({@code BlockManipulationClient}),
 * so a click places it in front of the portal facing in.
 */
public final class IPPortalHopperAim {
    private IPPortalHopperAim() {
    }

    /** Whether {@code player} holds what would be placed facing into a portal block (client worlds only). */
    public static boolean aims(final @Nullable Player player) {
        if (player == null || !player.level().isClientSide() || !IPGlobal.hoppersThroughPortals(true)) {
            return false;
        }
        final ItemStack main = player.getMainHandItem();
        return main.isEmpty() ? isHopperItem(player.getOffhandItem()) : isHopperItem(main);
    }

    private static boolean isHopperItem(final ItemStack stack) {
        return stack.getItem() instanceof final BlockItem item && IPPortalCapabilities.isHopperLike(item.getBlock());
    }

    /**
     * Whether the crosshair stops at the block at {@code pos} as at a portal block it can click (client worlds): a
     * portal block holding a Create part's lone bridge piece ({@code IPPortalPieceTargets}), or any portal block for a
     * player who {@link #aims}.
     */
    public static boolean isClickTarget(final BlockGetter level, final BlockPos pos, final @Nullable Player player) {
        final BlockState state = level.getBlockState(pos);
        return state.getBlock() == PortalPlaceholderBlock.instance && clickShape(level, pos, state, player) != null;
    }

    /**
     * What the crosshair hits in the portal block at {@code pos}, {@code state}: the lone bridge piece in it, else the
     * portal block's own shape for a player who {@link #aims}; null when it passes into the portal.
     */
    public static @Nullable VoxelShape clickShape(final BlockGetter level, final BlockPos pos, final BlockState state,
                                                  final @Nullable Player player) {
        final VoxelShape piece = PortalPlaceholderBlock.bridgePiece(level, pos);
        return piece != null || !aims(player) ? piece : state.getShape(level, pos);
    }

    /** The same for the entity of a raytrace's collision context. */
    public static @Nullable VoxelShape clickShape(final BlockGetter level, final BlockPos pos, final BlockState state,
                                                  final CollisionContext context) {
        final Player player = context instanceof final EntityCollisionContext entityContext
            && entityContext.getEntity() instanceof final Player entity ? entity : null;
        return clickShape(level, pos, state, player);
    }

    /**
     * The facing a dropper placed by {@code context} takes: into the portal block clicked, on its plane's face, or
     * null when it was not placed against one.
     */
    public static @Nullable Direction dropperFacing(final BlockPlaceContext context) {
        if (!IPGlobal.hoppersThroughPortals(context.getLevel().isClientSide())) {
            return null;
        }
        final Direction face = context.getClickedFace();
        final BlockPos clicked = context.getClickedPos().relative(face.getOpposite());
        final BlockState state = context.getLevel().getBlockState(clicked);
        if (state.getBlock() == PortalPlaceholderBlock.instance) {
            return state.getValue(PortalPlaceholderBlock.AXIS) == face.getAxis() ? face.getOpposite() : null;
        }
        // into a portal laid on the block clicked
        return IPWallPortalCapabilities.coveredAt(context.getLevel(), clicked, face) ? face.getOpposite() : null;
    }
}
