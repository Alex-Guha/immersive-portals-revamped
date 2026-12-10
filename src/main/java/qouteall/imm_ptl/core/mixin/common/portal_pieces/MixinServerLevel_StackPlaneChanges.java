/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.portal_pieces;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.portal_pieces.IPStackPlaneCapabilities;

/**
 * A block changing on the layer against a dimension stack's floor or ceiling tells the parts across the plane that face
 * it, as a portal block tells the parts facing it of the block beside it; one put in the hidden layer behind the plane
 * is logged ({@link IPStackPlaneCapabilities#onBlockChanged}).
 */
@Mixin(ServerLevel.class)
public abstract class MixinServerLevel_StackPlaneChanges {
    @Inject(method = "onBlockStateChange", at = @At("HEAD"))
    private void ip_tellAcrossStackPlane(final BlockPos pos, final BlockState before, final BlockState after, final CallbackInfo ci) {
        IPStackPlaneCapabilities.onBlockChanged((ServerLevel) (Object) this, pos, after);
    }
}
