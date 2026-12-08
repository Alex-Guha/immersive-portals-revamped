/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.compat.sable_straddle.IPStraddle;

/**
 * A block change wakes the ships straddling a portal into this level whose far halves touch it, as Sable wakes this
 * level's own ships ({@link IPStraddle#wakeImagesAt}). Otherwise a ship resting on blocks past a portal's plane stays
 * asleep when they are broken under it.
 */
@Mixin(value = SubLevelPhysicsSystem.class, remap = false)
public abstract class MixinSablePhysicsSystem_WakeImages {
    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method = "wakeUpObjectsAt", at = @At("HEAD"), require = 0)
    private void ip_wakeImages(final int x, final int y, final int z, final CallbackInfo ci) {
        IPStraddle.wakeImagesAt(this.level, x, y, z);
    }
}
