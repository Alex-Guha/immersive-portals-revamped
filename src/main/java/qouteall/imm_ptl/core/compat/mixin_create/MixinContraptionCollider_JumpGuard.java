/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_create;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.ContraptionCollider;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.create_integration.IPContraptionJumps;

/**
 * A contraption that jumped this tick (a train carriage's copy placed at another portal of its own level, a step
 * between the world and a ship's plot) counts as not moving for Create's entity collision, whose block scan grows with
 * the step and froze the game for up to half a minute ({@link IPContraptionJumps}). The value is
 * {@code contraptionMotion}, the first {@code subtract} in {@code collideEntities}, after Sable's redirects of the
 * position and previous position onto a ship's pose.
 */
@Mixin(value = ContraptionCollider.class, remap = false)
public class MixinContraptionCollider_JumpGuard {
    @ModifyExpressionValue(
        method = "collideEntities",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/phys/Vec3;subtract(Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;",
            ordinal = 0),
        require = 1
    )
    private static Vec3 ip_noJumpMotion(Vec3 motion, @Local(argsOnly = true) AbstractContraptionEntity contraption) {
        return IPContraptionJumps.collisionMotion(contraption, motion);
    }
}
