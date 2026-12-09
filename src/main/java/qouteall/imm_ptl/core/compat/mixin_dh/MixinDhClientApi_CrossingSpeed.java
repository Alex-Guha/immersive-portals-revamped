/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_dh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3d;
import com.seibel.distanthorizons.core.api.internal.ClientApi;
import com.seibel.distanthorizons.core.util.math.DhVec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.dh_integration.IPDhCrossingSpeed;

/** A portal crossing is not camera movement for DH's speed average ({@link IPDhCrossingSpeed}). */
@Mixin(value = ClientApi.class, remap = false)
public class MixinDhClientApi_CrossingSpeed {
    @WrapOperation(
        method = "renderLodLayer",
        at = @At(
            value = "INVOKE",
            target = "Lcom/seibel/distanthorizons/core/util/math/DhVec3d;getDistance(Lcom/seibel/distanthorizons/api/objects/math/DhApiVec3d;)D"
        ),
        require = 0
    )
    private double ip_crossingIsNoMovement(DhVec3d camera, DhApiVec3d lastCamera, Operation<Double> original) {
        double distance = original.call(camera, lastCamera);
        return IPDhCrossingSpeed.takeCrossing() ? 0.0 : distance;
    }
}
