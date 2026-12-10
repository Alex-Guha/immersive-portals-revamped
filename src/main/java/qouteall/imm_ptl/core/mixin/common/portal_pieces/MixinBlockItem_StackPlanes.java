/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.portal_pieces;

import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.portal_pieces.IPStackPlanePlacement;

/** A block placed against a face on a dimension stack's plane goes where it is seen ({@link IPStackPlanePlacement}). */
@Mixin(BlockItem.class)
public abstract class MixinBlockItem_StackPlanes {
    @Shadow
    public abstract InteractionResult place(BlockPlaceContext context);

    @Inject(method = "place", at = @At("HEAD"), cancellable = true)
    private void ip_placeAcrossStackPlane(final BlockPlaceContext context, final CallbackInfoReturnable<InteractionResult> cir) {
        final BlockPlaceContext moved = IPStackPlanePlacement.across(context);
        if (moved != null) {
            cir.setReturnValue(this.place(moved));
        } else {
            IPStackPlanePlacement.logIfHidden(context);
        }
    }
}
