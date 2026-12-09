/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.sable_integration.IPGroundRays;

/**
 * The tracks of Create: Tracks and of its fork Tracks+ (same mod id and class) find the ground past the plane of a portal
 * their ship straddles in the destination ({@link IPGroundRays}). Create: Tracks casts in an overload of
 * {@code computeMaxExtensionToTerrain} (a name alone selects only the first overload: hence the {@code *}); Tracks+ in
 * its probes, down and ahead, which that method calls.
 */
@Mixin(targets = "dev.qwxon.tracks.content.blocks.sable_track.SableTrackBlockEntity", remap = false)
public abstract class MixinSableTrackBlockEntity_Portals {
    @WrapOperation(method = {"computeMaxExtensionToTerrain*", "tracks$verticalSampleProbe", "tracks$probeForwardStep"}, require = 0,
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private BlockHitResult ip_groundPastPortals(final Level level, final ClipContext context, final Operation<BlockHitResult> original) {
        return IPGroundRays.clip(level, (BlockEntity) (Object) this, context, c -> original.call(level, c));
    }

    @WrapOperation(method = {"sable$physicsTick", "computeMaxExtension"}, require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private BlockState ip_groundBlockPastPortals(final Level level, final BlockPos pos, final Operation<BlockState> original) {
        return original.call(IPGroundRays.levelOf(level, pos), pos);
    }
}
