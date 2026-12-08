/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.drill.DrillBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.create_integration.IPDrillPortals;

/**
 * A drill breaking a block past a portal's plane ({@link IPDrillPortals}) skips Create's cobblestone generator
 * shortcut: it reads the generator around the drill's own position, a plot position of a level the breaking does not
 * run in, where it could load chunks.
 */
@Mixin(value = DrillBlockEntity.class, remap = false)
public abstract class MixinDrillBlockEntity_Portals {
    @WrapOperation(method = "onBlockBroken", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/drill/DrillBlockEntity;optimiseCobbleGen(Lnet/minecraft/world/level/block/state/BlockState;)Z"))
    private boolean ip_noCobbleGenPastPlane(final DrillBlockEntity self, final BlockState state, final Operation<Boolean> original) {
        return !IPDrillPortals.isBreakingFar() && original.call(self, state);
    }
}
