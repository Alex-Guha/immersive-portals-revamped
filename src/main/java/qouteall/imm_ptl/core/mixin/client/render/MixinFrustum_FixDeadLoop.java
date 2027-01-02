/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.mixin.client.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.FrustumIntersection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.render.TransformationManager;
import qouteall.q_misc_util.Helper;
import qouteall.q_misc_util.my_util.LimitedLogger;

// Immersive Aeronautics: priority 2000, as an injection at a call crashes if another mod overwrites the method at the
// same or a higher priority
@Mixin(value = Frustum.class, priority = 2000)
public abstract class MixinFrustum_FixDeadLoop {
    @Unique
    private static final LimitedLogger ip_limitedLogger = new LimitedLogger(10);
    
    /**
     * Make it to not deadloop when using isometric view.
     * Also make it to not deadloop even if the projection matrix is broken. (In normal cases the projection should not be broken.)
     * Immersive Aeronautics: ends vanilla's loop through its condition instead of overwriting the method, so other mods'
     * injectors into it find their targets. The loop goes on until this answers -2 (inside).
     */
    @ModifyExpressionValue(
        method = "offsetToFullyIncludeCameraCube",
        at = @At(value = "INVOKE", target = "Lorg/joml/FrustumIntersection;intersectAab(FFFFFF)I", remap = false),
        require = 0
    )
    private int ip_limitSteps(int original, @Share("steps") LocalIntRef steps) {
        if (original == FrustumIntersection.INSIDE || TransformationManager.isIsometricView) {
            return FrustumIntersection.INSIDE;
        }
        
        if (steps.get() >= 10) {
            ip_limitedLogger.invoke(() -> {
                Helper.err("the projection matrix and the frustum are abnormal");
                new Throwable().printStackTrace();
            });
            return FrustumIntersection.INSIDE;
        }
        
        steps.set(steps.get() + 1);
        return original;
    }
}
