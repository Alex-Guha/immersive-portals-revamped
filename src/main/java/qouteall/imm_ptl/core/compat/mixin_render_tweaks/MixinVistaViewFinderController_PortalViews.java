/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * While the player controls a Vista viewfinder, Vista's {@code CameraMixin} places every {@code Camera.setup} at the
 * viewfinder ({@code ViewFinderController.setupCamera}) and cancels the rest of it, IP's own hooks at its end included
 * ({@code MixinCamera}, which moves a portal view's camera to the view's position). The camera of a view through a
 * portal stayed at the viewfinder, in the other world's coordinates: the portal showed only that world's backdrop.
 * In a portal view the camera is moved to the view's position after Vista placed it; Vista's rotation stays, and IP adds
 * the portal's own on top of it, as for the player's camera.
 */
@Mixin(targets = "net.mehvahdjukaar.vista.client.ViewFinderController", remap = false)
public class MixinVistaViewFinderController_PortalViews {
    @ModifyReturnValue(method = "setupCamera", at = @At("RETURN"), require = 0)
    private static boolean ip_moveToPortalView(boolean placed, Camera camera) {
        if (placed && WorldRenderInfo.isRendering()) {
            WorldRenderInfo.adjustCameraPos(camera);
        }
        return placed;
    }
}
