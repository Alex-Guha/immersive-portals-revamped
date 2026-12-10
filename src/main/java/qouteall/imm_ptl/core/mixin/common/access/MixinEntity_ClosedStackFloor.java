/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.access;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.access.IPClosedStackFloor;

/** A dimension stack's floor closed for the entity is solid for it ({@link IPClosedStackFloor}). */
@Mixin(Entity.class)
public abstract class MixinEntity_ClosedStackFloor {
    @Inject(method = "move", at = @At("TAIL"))
    private void ip_standOnClosedFloor(final MoverType type, final Vec3 movement, final CallbackInfo ci) {
        IPClosedStackFloor.afterMove((Entity) (Object) this);
    }
}
