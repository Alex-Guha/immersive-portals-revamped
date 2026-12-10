/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.portal_pieces;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalAcross;

/**
 * Capabilities a portal block lends from the block across the portal go stale with that block's: NeoForge's invalidation
 * there is passed on to the portal block ({@link IPPortalAcross#onInvalidated}).
 */
@Mixin(ServerLevel.class)
public abstract class MixinServerLevel_PortalCapabilities {
    @Inject(method = "invalidateCapabilities(Lnet/minecraft/core/BlockPos;)V", at = @At("TAIL"))
    private void ip_passOnInvalidation(final BlockPos pos, final CallbackInfo ci) {
        IPPortalAcross.onInvalidated((ServerLevel) (Object) this, pos);
    }

    @Inject(method = "invalidateCapabilities(Lnet/minecraft/world/level/ChunkPos;)V", at = @At("TAIL"))
    private void ip_passOnChunkInvalidation(final ChunkPos pos, final CallbackInfo ci) {
        IPPortalAcross.onInvalidated((ServerLevel) (Object) this, pos);
    }
}
