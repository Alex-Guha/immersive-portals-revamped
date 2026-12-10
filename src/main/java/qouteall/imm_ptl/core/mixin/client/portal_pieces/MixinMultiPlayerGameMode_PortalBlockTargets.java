/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.client.portal_pieces;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.portal_pieces.IPPortalHopperAim;
import qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;

/**
 * The crosshair can be on a portal block: a Create part's lone bridge piece in it ({@code IPPortalPieceTargets}), or
 * the portal block itself with a hopper in hand ({@link IPPortalHopperAim}), so blocks can be placed against it. Hitting
 * it must not break the portal block.
 */
@Mixin(MultiPlayerGameMode.class)
public class MixinMultiPlayerGameMode_PortalBlockTargets {
    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true, require = 1)
    private void ip_keepPortalBlock(final BlockPos pos, final Direction face, final CallbackInfoReturnable<Boolean> cir) {
        if (isTarget(pos)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "continueDestroyBlock", at = @At("HEAD"), cancellable = true, require = 1)
    private void ip_keepPortalBlockHeld(final BlockPos pos, final Direction face, final CallbackInfoReturnable<Boolean> cir) {
        if (isTarget(pos)) {
            cir.setReturnValue(false);
        }
    }

    private static boolean isTarget(final BlockPos pos) {
        final Minecraft client = Minecraft.getInstance();
        return client.level != null && client.level.getBlockState(pos).getBlock() == PortalPlaceholderBlock.instance
            && (PortalPlaceholderBlock.bridgePiece(client.level, pos) != null || IPPortalHopperAim.aims(client.player));
    }
}
