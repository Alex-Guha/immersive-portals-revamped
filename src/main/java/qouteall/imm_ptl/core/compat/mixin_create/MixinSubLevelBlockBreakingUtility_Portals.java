/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.ryanhcode.sable.neoforge.mixinhelper.compatibility.create.block_breakers.SubLevelBlockBreakingUtility;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.create_integration.IPDrillPortals;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;

import java.util.List;
import java.util.function.BiPredicate;

/**
 * Sable's search for the block a drill or saw on a ship breaks sees, past the plane of a portal the ship straddles, the
 * destination's blocks instead of the own level's behind the portal ({@link IPDrillPortals}). Positions stay those of
 * the own level, so the search's distances and its own-ship check are unchanged.
 */
@Mixin(value = SubLevelBlockBreakingUtility.class, remap = false)
public abstract class MixinSubLevelBlockBreakingUtility_Portals {
    @WrapMethod(method = "findBreakingPos", require = 0)
    private static BlockPos ip_searchFarSides(final BiPredicate<BlockPos, BlockState> canBreak, final SubLevel subLevel,
                                              final Level level, final Vec3 facing, final Vec3 center,
                                              final BlockPos breakingPos, final Operation<BlockPos> original) {
        if (level.isClientSide()) {
            // contraption drills search on the client too: never touch the server thread's search
            return original.call(canBreak, subLevel, level, facing, center, breakingPos);
        }
        final List<IPStraddle.FarSide> previous = IPDrillPortals.beginSearch(subLevel);
        try {
            return original.call(canBreak, subLevel, level, facing, center, breakingPos);
        } finally {
            IPDrillPortals.endSearch(previous);
        }
    }

    @WrapOperation(method = "collectBlocksInBounds", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
    private static BlockState ip_readFarBlock(final Level level, final BlockPos pos, final Operation<BlockState> original) {
        final BlockState far = level.isClientSide() ? null : IPDrillPortals.searchState(pos);
        return far != null ? far : original.call(level, pos);
    }
}
