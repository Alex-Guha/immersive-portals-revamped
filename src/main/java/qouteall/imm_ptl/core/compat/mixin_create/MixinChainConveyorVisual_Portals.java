/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorBlockEntity;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorPackage;
import com.simibubi.create.content.kinetics.chainConveyor.ChainConveyorVisual;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.create_integration.IPCreateChainPortalPackages;

/** With Flywheel: packages at or past a portal's plane are drawn cut there (IPCreateChainPortalPackages), not whole. */
@Mixin(value = ChainConveyorVisual.class, remap = false)
public abstract class MixinChainConveyorVisual_Portals {
    @WrapOperation(method = "beginFrame", at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorVisual;setupBoxVisual(Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorBlockEntity;Lcom/simibubi/create/content/kinetics/chainConveyor/ChainConveyorPackage;F)V"))
    private void ip_notPastThePlane(final ChainConveyorVisual visual, final ChainConveyorBlockEntity be, final ChainConveyorPackage box,
                                    final float partialTicks, final Operation<Void> original) {
        if (!IPCreateChainPortalPackages.ours(be, box)) {
            original.call(visual, be, box, partialTicks);
        }
    }
}
