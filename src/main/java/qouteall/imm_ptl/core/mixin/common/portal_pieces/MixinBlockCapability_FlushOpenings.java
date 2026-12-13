/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.portal_pieces;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.BlockCapability;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalCapabilities;
import qouteall.imm_ptl.core.compat.portal_pieces.IPStackPlaneCapabilities;
import qouteall.imm_ptl.core.compat.portal_pieces.IPWallPortalCapabilities;

/**
 * Every block capability lookup goes through here, direct or cached: a lookup at the cell just behind a dimension stack's
 * floor or ceiling, on its face towards the plane's front, is answered with the capability of the block across the plane
 * ({@link IPStackPlaneCapabilities}), and so is a lookup at a block a portal lies on, on the face the portal covers
 * ({@link IPWallPortalCapabilities}). Any other lookup is left alone after a check of the context, the height and an index.
 */
@Mixin(value = BlockCapability.class, remap = false)
public abstract class MixinBlockCapability_FlushOpenings {
    @Inject(
        method = "getCapability(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/block/entity/BlockEntity;Ljava/lang/Object;)Ljava/lang/Object;",
        at = @At("HEAD"), cancellable = true
    )
    private void ip_acrossFlushOpening(final Level level, final BlockPos pos, final BlockState state, final BlockEntity blockEntity,
                                       final Object context, final CallbackInfoReturnable<Object> cir) {
        final BlockCapability<?, ?> capability = (BlockCapability<?, ?>) (Object) this;
        Object answer = IPStackPlaneCapabilities.lookUp(capability, level, pos, context);
        if (IPPortalCapabilities.isPass(answer)) {
            answer = IPWallPortalCapabilities.lookUp(capability, level, pos, context);
        }
        if (!IPPortalCapabilities.isPass(answer)) {
            cir.setReturnValue(answer);
        }
    }
}
