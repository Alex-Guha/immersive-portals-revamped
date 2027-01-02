/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 * Follows IPSable 0.5.0's MixinPlayer_Collision (its priority) by r2smith141 (Apache License 2.0).
 */
package qouteall.imm_ptl.core.mixin.common.collision;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.collision.PortalCollisionHandler;
import qouteall.imm_ptl.core.ducks.IEEntity;

@SuppressWarnings("resource")
// Immersive Aeronautics: priority 2000, to be outside Sable's wrap of the same call (player_standup.PlayerMixin): the box
// cut at the portal reaches it, and it adds the ship blocks to that box.
@Mixin(value = Player.class, priority = 2000)
public abstract class MixinPlayer_Collision {
    
    /**
     * Immersive Aeronautics: wraps the check instead of overwriting the method, so what other mods change in it (Create,
     * Gravity Control, Pym) still applies.
     */
    @WrapOperation(
        method = "canPlayerFitWithinBlocksAndEntitiesWhen",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"
        ),
        require = 0
    )
    private boolean ip_fitOnThisSideOfPortal(Level level, Entity entity, AABB box, Operation<Boolean> original) {
        // vanilla passes the box deflated: undone for the cut, so that the face in the portal plane is deflated too
        AABB activeCollisionBox = ((IEEntity) entity).ip_getActiveCollisionBox(box.inflate(1.0E-7));
        if (activeCollisionBox == null) {
            return true;
        }
        // TODO check the issue of wrongly crouch after going through a scaling portal
        //  when head is touching ceiling because of floating point error
        return original.call(level, entity, activeCollisionBox.deflate(1.0E-7));
    }

    // Immersive Aeronautics: the edge check of a sneaking player looks for ground in the player's own world only. With
    // the eyes in the overworld and the feet on a stack's stairs in the nether it found none, and the player could not
    // take a step.
    @Inject(method = "canFallAtLeast", at = @At("RETURN"), cancellable = true)
    private void ip_onCanFallAtLeast(double x, double z, float distance, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) {
            return;
        }

        LivingEntity this_ = (LivingEntity) (Object) this;
        PortalCollisionHandler collisionHandler = ((IEEntity) this_).ip_getPortalCollisionHandler();
        if (collisionHandler == null) {
            return;
        }

        AABB box = this_.getBoundingBox();
        AABB ground = new AABB(
            box.minX + x, box.minY - distance - 1.0E-5F, box.minZ + z,
            box.maxX + x, box.minY, box.maxZ + z
        );
        if (collisionHandler.hasBlocksBehindPortal(this_, ground)) {
            cir.setReturnValue(false);
        }
    }
}
