/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.client.portal_pieces;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalPieceWalk;

/**
 * A block change in any client world may add or remove the far half of a pipe at a portal ({@link IPCreatePortalPipeStubs})
 * or a track's bridge ({@link IPCreatePortalTrackStubs}), or a half shaft in a portal block ({@link IPCreatePortalShaftHalves}),
 * or a belt's look at a portal ({@link IPCreatePortalBeltLook}).
 */
@Mixin(ClientLevel.class)
public abstract class MixinClientLevel_PortalPieces {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void ip$portalPieces(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        IPPortalPieceWalk.onBlockChanged((ClientLevel) (Object) this, pos, oldState, newState, flags);
    }
}
