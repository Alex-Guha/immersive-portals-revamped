/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.offroad.content.blocks.wheel_mount.WheelMountBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.compat.create_integration.IPWheelPortals;

import java.util.ArrayList;
import java.util.List;

/**
 * Offroad's wheels find the ground past the plane of a portal their ship straddles in the destination
 * ({@link IPWheelPortals}).
 */
@Mixin(value = WheelMountBlockEntity.class, remap = false)
public abstract class MixinWheelMountBlockEntity_Portals {
    /** The blocks the last ground cast found past a portal, for their friction. */
    @Unique
    private final List<IPWheelPortals.FarHit> ip_farHits = new ArrayList<>(3);

    @Inject(method = "computeMaxExtensionToTerrain", at = @At("HEAD"), require = 0)
    private void ip_forgetFarHits(final CallbackInfoReturnable<?> cir) {
        this.ip_farHits.clear();
    }

    @WrapOperation(method = "computeMaxExtensionToTerrain", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult ip_groundPastPortals(final Level level, final ClipContext context, final Operation<BlockHitResult> original) {
        return IPWheelPortals.clip(level, (BlockEntity) (Object) this, context, c -> original.call(level, c), this.ip_farHits);
    }

    @WrapOperation(method = "sable$physicsTick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState ip_groundBlockPastPortals(final Level level, final BlockPos pos, final Operation<BlockState> original) {
        final IPWheelPortals.FarHit far = this.ip_farHits.isEmpty() ? null : IPWheelPortals.farHitAt(this.ip_farHits, pos);
        return far != null ? original.call(far.level(), far.pos()) : original.call(level, pos);
    }
}
