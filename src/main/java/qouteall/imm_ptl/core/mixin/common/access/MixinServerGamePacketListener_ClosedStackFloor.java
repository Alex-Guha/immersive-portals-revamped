/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.access;

import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.access.IPClosedStackFloor;

/** A player standing on a closed stack floor is not floating ({@link IPClosedStackFloor}). */
@Mixin(ServerGamePacketListenerImpl.class)
public class MixinServerGamePacketListener_ClosedStackFloor {
    @Inject(method = "noBlocksAround", at = @At("RETURN"), cancellable = true, require = 0)
    private void ip_closedFloorIsGround(final Entity entity, final CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && IPClosedStackFloor.isOnClosedFloor(entity)) {
            cir.setReturnValue(false);
        }
    }
}
