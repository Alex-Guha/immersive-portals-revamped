/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import qouteall.imm_ptl.core.compat.sable_integration.IPGroundRays;

/**
 * Bits 'n' Tracks (Community Edition) reads the grip of the ground its cogwheels and belts found (the block, rain on it)
 * in the world that ground is in: a destination for ground found past a portal ({@link IPGroundRays}).
 */
@Mixin(targets = "dev.qwxon.bitsntracks.physics.BntGround", remap = false)
public abstract class MixinBntGround_Portals {
    @ModifyVariable(method = "of(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Ldev/qwxon/bitsntracks/physics/BntGround$Surface;",
        at = @At("HEAD"), argsOnly = true, require = 0)
    private static Level ip_groundLevel(final Level level, @Local(argsOnly = true) final BlockPos pos) {
        return IPGroundRays.levelOf(level, pos);
    }
}
