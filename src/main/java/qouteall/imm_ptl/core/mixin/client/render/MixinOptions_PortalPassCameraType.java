/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.client.render;

import net.minecraft.client.CameraType;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * Immersive Aeronautics: the camera type does not change while a portal view is drawn. Mods check their own camera
 * types in every {@code GameRenderer.renderLevel}, portal passes included: Sable resets its contraption views
 * (sub-level view, locked and unlocked) to first person when the seat's ship is not in {@code Minecraft.level}, which in
 * a portal pass is the viewed world, so any portal in view threw the player out of them. The pass keeps the real camera
 * type, which Sable's other camera code reads too: whether the camera turns with the ship differs between the locked and
 * the unlocked view.
 */
@Mixin(Options.class)
public class MixinOptions_PortalPassCameraType {
    @Inject(method = "setCameraType", at = @At("HEAD"), cancellable = true)
    private void ip_keepCameraTypeInPortalViews(CameraType cameraType, CallbackInfo ci) {
        if (WorldRenderInfo.isRendering()) {
            ci.cancel();
        }
    }
}
