/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorConnectionPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.create_integration.IPChainPortalLinks;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortals;

/** The wrench on a chain through a portal: Create would look its other wheel up at the unfolded spot, where there is none. */
@Mixin(value = ChainConveyorConnectionPacket.class, remap = false)
public abstract class MixinChainConveyorConnectionPacket_Portals {
    @Shadow
    @Final
    private BlockPos targetPos;
    @Shadow
    @Final
    private boolean connect;

    @Inject(method = "applySettings(Lnet/minecraft/server/level/ServerPlayer;Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorBlockEntity;)V",
            at = @At("HEAD"), cancellable = true)
    private void ip_wrenchThroughPortal(final ServerPlayer player, final ChainConveyorBlockEntity be, final CallbackInfo ci) {
        final BlockPos offset = this.targetPos.subtract(be.getBlockPos());
        if (((IPChainPortalLinks) be).ip_portalLinks().containsKey(offset)) {
            if (!this.connect) {
                IPCreateChainPortals.wrenchOff(player, be, offset);
            }
            ci.cancel();
        }
    }
}
