/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import com.simibubi.create.content.kinetics.saw.SawBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.create_integration.IPDrillPortals;

/**
 * A saw felling a tree past a portal's plane ({@link IPDrillPortals}) throws the logs away from itself through the
 * portal. Create (and Sable's correction for ships) measure the throw from the saw's position, a plot position of a
 * level the felling does not run in.
 */
@Mixin(value = SawBlockEntity.class, remap = false)
public abstract class MixinSawBlockEntity_Portals extends BlockBreakingKineticBlockEntity {
    public MixinSawBlockEntity_Portals(final BlockEntityType<?> type, final BlockPos pos, final BlockState state) {
        super(type, pos, state);
    }

    @WrapOperation(method = "dropItemFromCutTree", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/item/ItemEntity;setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V"))
    private void ip_throwFromFarSaw(final ItemEntity item, final Vec3 motion, final Operation<Void> original) {
        original.call(item, IPDrillPortals.treeDropMotion(item.position(), this.breakingPos, motion));
    }
}
