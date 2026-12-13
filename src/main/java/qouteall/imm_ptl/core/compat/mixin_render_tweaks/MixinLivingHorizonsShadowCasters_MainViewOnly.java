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
 * Keeps Living Horizons' entity shadow casters to the player's own view. It starts a new list at the start of every
 * {@code LevelRenderer.renderLevel} and records each entity drawn, for its world light's shadows. A portal pass, inside
 * the main {@code renderLevel} and after its entities, emptied the main view's list and filled it with the portal
 * world's entities, at their own coordinates. With the frame not restarted and no entity begun in a portal pass,
 * nothing is recorded there.
 */
@Mixin(
    targets = "dev.thekryzzz.livinghorizons.client.grade.ShadowCasters",
    remap = false
)
public class MixinLivingHorizonsShadowCasters_MainViewOnly {
    @Inject(
        method = "newFrame",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private static void ip_keepMainFrame(CallbackInfo ci) {
        if (PortalRendering.isRendering()) {
            ci.cancel();
        }
    }
    
    @Inject(
        method = "begin(Lnet/minecraft/world/entity/Entity;)V",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private static void ip_noCastersFromPortalViews(CallbackInfo ci) {
        if (PortalRendering.isRendering()) {
            ci.cancel();
        }
    }
}
