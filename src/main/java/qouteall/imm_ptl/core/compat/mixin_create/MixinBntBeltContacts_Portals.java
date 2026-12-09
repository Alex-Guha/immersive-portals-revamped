/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.sable_integration.IPGroundRays;

/**
 * The belt spans of Bits 'n' Tracks (Community Edition), sampled for the ground between its cogwheels, find it past the
 * plane of a portal their ship straddles in the destination ({@link IPGroundRays}).
 */
@Mixin(targets = "dev.qwxon.bitsntracks.physics.BntBeltContacts", remap = false)
public abstract class MixinBntBeltContacts_Portals {
    @WrapOperation(method = "sample", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult ip_groundPastPortals(final Level level, final ClipContext context, final Operation<BlockHitResult> original,
                                                       @Local(argsOnly = true) final ServerSubLevel ship) {
        return IPGroundRays.clip(level, ship, context, c -> original.call(level, c));
    }
}
