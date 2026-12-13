/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

/**
 * Keeps Living Horizons' frame matrices to the player's own view. It captures the view rotation and projection at the
 * start of every {@code LevelRenderer.renderLevel}, and its world light (ground fog, shadows, light shafts) and sun
 * glare read them after the world is drawn. IP's portal passes run inside the main {@code renderLevel}, so the main
 * view's effect used the last portal's camera, which changes from frame to frame as portals come in and out of view:
 * the fog flickered while a portal was on screen. Its effect does not run in portal passes
 * ({@code MixinPostChain_PortalPassSkip}), so nothing there needs the portal's matrices.
 */
@Mixin(
    targets = "dev.thekryzzz.livinghorizons.compat.FrameMatrices",
    remap = false
)
public class MixinLivingHorizonsFrameMatrices_MainViewOnly {
    @Inject(
        method = "capture",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private static void ip_mainViewOnly(CallbackInfo ci) {
        if (PortalRendering.isRendering()) {
            ci.cancel();
        }
    }
}
