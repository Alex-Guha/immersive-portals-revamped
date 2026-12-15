/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.render.context_management.RenderStates;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * Aeronautics Camera Sync tilts the camera with the ship the player stands on, at the end of {@code Camera.setup},
 * for the main camera only ({@code CameraController.forMainCamera}: {@code camera == gameRenderer.getMainCamera()}).
 * A portal pass swaps its own camera in as the main camera ({@code MyGameRenderer.switchAndRenderTheWorld}), so ACS
 * took every portal view for the player's eye: it moved the portal camera about the player's feet (tens of blocks off
 * through a nether portal on a tilted ship) and recomputed its shared state from there (its wall check pulled the
 * player's own tilt towards level while a portal was in view; one extra smoothing step per portal).
 * <p>
 * In a portal pass ACS is told this is not the main camera, and the portal camera gets the tilt ACS gave the main
 * camera, on top of its own rotation, so the view through the portal turns with the player's view. The tilt is taken
 * from the main camera rather than its whole rotation: the cross-portal view (the camera itself behind a portal, as in
 * third person) skips the main view's {@code renderLevel}, so the main camera is not set up that frame and its
 * rotation is the one from before the camera went through. The tilt is the main camera's rotation against the one it
 * had when ACS started on it (this method is ACS's first call there), not against its yaw and pitch: Sable rewrites
 * those from the whole rotation, ship roll included, for a player seated on a ship. Its position already comes from
 * the main camera ({@code PortalRendering.getRenderingCameraPos}). ACS 1.3.6 checks the camera inline and is not
 * covered.
 */
@Mixin(targets = "com.playsi.aero_cam_sync.client.tilt.CameraController", remap = false)
public class MixinAcsCameraController_PortalPass {
    // The main camera's rotation when ACS last started on it, before its tilt
    @Unique
    private static final Quaternionf ip_mainBeforeTilt = new Quaternionf();
    @Unique
    private static Camera ip_mainRecorded;

    @Inject(method = "forMainCamera", at = @At("HEAD"), cancellable = true, require = 0)
    private static void ip_notMainInPortalPass(Camera camera, CallbackInfoReturnable<Object> cir) {
        Camera gameCamera = Minecraft.getInstance().gameRenderer.getMainCamera();
        if (!WorldRenderInfo.isRendering()) {
            if (camera == gameCamera) {
                ip_mainBeforeTilt.set(camera.rotation());
                ip_mainRecorded = camera;
            }
            return;
        }
        Camera mainCamera = RenderStates.originalCamera;
        if (mainCamera == null || camera == mainCamera || camera != gameCamera) {
            return;
        }
        if (ip_mainRecorded == mainCamera) {
            Quaternionf tilt = new Quaternionf(mainCamera.rotation()).mul(new Quaternionf(ip_mainBeforeTilt).conjugate());
            camera.rotation().premul(tilt);
        }
        cir.setReturnValue(null);
    }
}
