/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.sable_integration.IPGroundRays;

/**
 * The flanged cogwheels of Bits 'n' Tracks (Community Edition) find the ground past the plane of a portal their ship
 * straddles in the destination ({@link IPGroundRays}): they cast in {@code castGround}, their belt spans in
 * {@link MixinBntBeltContacts_Portals}, and the block hit is read in {@code BntGround.of} ({@link MixinBntGround_Portals}).
 */
@Mixin(targets = "dev.qwxon.bitsntracks.physics.BntPhysicsEvents", remap = false)
public abstract class MixinBntPhysicsEvents_Portals {
    @WrapOperation(method = "castGround", require = 0, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
    private static BlockHitResult ip_groundPastPortals(final Level level, final ClipContext context, final Operation<BlockHitResult> original,
                                                       @Local(argsOnly = true) final KineticBlockEntity wheel) {
        return IPGroundRays.clip(level, wheel, context, c -> original.call(level, c));
    }
}
