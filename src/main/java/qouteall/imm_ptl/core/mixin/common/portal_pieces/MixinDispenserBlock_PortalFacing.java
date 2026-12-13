/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.portal_pieces;

import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalHopperAim;

/**
 * A dropper placed against a portal block, or against the face of a block a portal lies flush on, faces into the
 * portal, as a hopper does ({@link IPPortalHopperAim#dropperFacing}).
 */
@Mixin(DispenserBlock.class)
public abstract class MixinDispenserBlock_PortalFacing {
    @Inject(method = "getStateForPlacement", at = @At("RETURN"), cancellable = true, require = 1)
    private void ip_faceIntoPortal(final BlockPlaceContext context, final CallbackInfoReturnable<BlockState> cir) {
        final BlockState placed = cir.getReturnValue();
        if (!((Object) this instanceof DropperBlock) || placed == null || !placed.hasProperty(DispenserBlock.FACING)) {
            return;
        }
        final Direction facing = IPPortalHopperAim.dropperFacing(context);
        if (facing != null) {
            cir.setReturnValue(placed.setValue(DispenserBlock.FACING, facing));
        }
    }
}
