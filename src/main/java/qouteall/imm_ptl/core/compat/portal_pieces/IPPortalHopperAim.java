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
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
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
        if (player == null || !player.level().isClientSide() || !IPGlobal.hoppersThroughPortals) {
            return false;
        }
        final ItemStack main = player.getMainHandItem();
        return main.isEmpty() ? isHopperItem(player.getOffhandItem()) : isHopperItem(main);
    }

    /** The same for the entity of a raytrace's collision context. */
    public static boolean aims(final CollisionContext context) {
        return context instanceof final EntityCollisionContext entityContext
            && entityContext.getEntity() instanceof final Player player && aims(player);
    }

    private static boolean isHopperItem(final ItemStack stack) {
        return stack.getItem() instanceof final BlockItem item
            && (item.getBlock() instanceof HopperBlock || item.getBlock() instanceof DropperBlock);
    }

    /**
     * The facing a dropper placed by {@code context} takes: into the portal block clicked, on its plane's face, or
     * null when it was not placed against one.
     */
    public static @Nullable Direction dropperFacing(final BlockPlaceContext context) {
        final Direction face = context.getClickedFace();
        final BlockPos clicked = context.getClickedPos().relative(face.getOpposite());
        final BlockState state = context.getLevel().getBlockState(clicked);
        if (IPGlobal.hoppersThroughPortals && state.getBlock() != PortalPlaceholderBlock.instance
            && IPWallPortalCapabilities.coveredAt(context.getLevel(), clicked, face)) {
            return face.getOpposite(); // into a portal laid on the block clicked
        }
        if (state.getBlock() != PortalPlaceholderBlock.instance || !IPGlobal.hoppersThroughPortals
            || state.getValue(PortalPlaceholderBlock.AXIS) != face.getAxis()) {
            return null;
        }
        return face.getOpposite();
    }
}
