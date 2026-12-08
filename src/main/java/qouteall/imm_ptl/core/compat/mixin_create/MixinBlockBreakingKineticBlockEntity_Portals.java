/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.create_integration.IPDrillPortals;
import qouteall.imm_ptl.core.compat.create_integration.IPFarBlocks;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;

import java.util.List;

/**
 * A drill or saw on a ship straddling a portal, whose block to break is past the plane ({@link IPDrillPortals}), reads,
 * cracks and breaks it in the portal's destination at the mapped position. Breaking runs with the block entity's level
 * and breaking position set to the destination's for the call, so what Create and its subclasses do there (drops,
 * trees a saw fells) happens where the block is. A breaker on a ship that straddles nothing runs unchanged.
 */
@Mixin(value = BlockBreakingKineticBlockEntity.class, remap = false)
public abstract class MixinBlockBreakingKineticBlockEntity_Portals extends BlockEntity {
    @Shadow
    protected BlockPos breakingPos;
    @Shadow
    protected int breakerId;

    /** This tick's block to break when it is past a plane, else null. */
    @Unique
    @Nullable
    private IPFarBlocks.Far ip_far;
    /** The destination block this breaker last sent cracks for, until it clears them. */
    @Unique
    @Nullable
    private IPFarBlocks.Far ip_cracked;

    public MixinBlockBreakingKineticBlockEntity_Portals(final BlockEntityType<?> type, final BlockPos pos, final BlockState state) {
        super(type, pos, state);
    }

    @Inject(method = "tick", at = @At("HEAD"), require = 0)
    private void ip_forgetFar(final CallbackInfo ci) {
        this.ip_far = null;
    }

    @Inject(method = "tick", require = 0, at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD, shift = At.Shift.AFTER,
            target = "Lcom/simibubi/create/content/kinetics/base/BlockBreakingKineticBlockEntity;breakingPos:Lnet/minecraft/core/BlockPos;"))
    private void ip_findFar(final CallbackInfo ci) {
        final List<IPStraddle.FarSide> sides = IPFarBlocks.farSides(this);
        this.ip_far = sides.isEmpty() || this.breakingPos == null ? null : IPFarBlocks.far(sides, this.breakingPos);
    }

    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState ip_readFarBlock(final Level level, final BlockPos pos, final Operation<BlockState> original) {
        final IPFarBlocks.Far far = this.ip_far;
        return far != null ? far.state() : original.call(level, pos);
    }

    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getDestroySpeed(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)F"))
    private float ip_farDestroySpeed(final BlockState state, final BlockGetter level, final BlockPos pos, final Operation<Float> original) {
        final IPFarBlocks.Far far = this.ip_far;
        return far != null ? original.call(state, far.level(), far.pos()) : original.call(state, level, pos);
    }

    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;destroyBlockProgress(ILnet/minecraft/core/BlockPos;I)V"))
    private void ip_farProgress(final Level level, final int id, final BlockPos pos, final int progress, final Operation<Void> original) {
        final IPFarBlocks.Far far = this.ip_far;
        if (far == null) {
            original.call(level, id, pos, progress);
            return;
        }
        IPDrillPortals.sendProgress(far, id, progress);
        this.ip_cracked = progress < 0 ? null : far;
    }

    @WrapOperation(method = "tick", require = 0, at = @At(value = "INVOKE",
            target = "Lcom/simibubi/create/content/kinetics/base/BlockBreakingKineticBlockEntity;onBlockBroken(Lnet/minecraft/world/level/block/state/BlockState;)V"))
    private void ip_breakInFarLevel(final BlockBreakingKineticBlockEntity self, final BlockState state, final Operation<Void> original) {
        final IPFarBlocks.Far far = this.ip_far;
        if (far == null) {
            original.call(self, state);
            return;
        }
        final Level ownLevel = this.level;
        final BlockPos ownBreakingPos = this.breakingPos;
        final Vec3 previous = IPDrillPortals.beginBreak(ownLevel, this.worldPosition, far);
        this.level = far.level();
        this.breakingPos = far.pos();
        try {
            original.call(self, state);
        } finally {
            this.level = ownLevel;
            this.breakingPos = ownBreakingPos;
            IPDrillPortals.endBreak(previous);
        }
    }

    @Inject(method = "invalidate", at = @At("HEAD"), require = 0)
    private void ip_clearFarCracks(final CallbackInfo ci) {
        final IPFarBlocks.Far cracked = this.ip_cracked;
        if (cracked != null) {
            this.ip_cracked = null;
            IPDrillPortals.sendProgress(cracked, this.breakerId, -1);
        }
    }
}
