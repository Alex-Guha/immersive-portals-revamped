/*
 * Immersive Portals Revamped - modified file.
 * Original: Immersive Portals for NeoForge (iPortalTeam; Apache License 2.0).
 * Modified for Immersive Portals Revamped, 2026; changes are marked "Immersive Aeronautics:"
 * in the code and summarised in changelog/. This project's changes are licensed under the
 * PolyForm Shield License 1.0.0; the original code stays under the Apache License 2.0. See NOTICE.
 */
package qouteall.imm_ptl.core.mixin.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.render.context_management.RenderStates;

@Mixin(value = GlStateManager.class, remap = false)
public abstract class MixinGlStateManager {
    
    @Shadow
    public static void _disableCull() {
        throw new RuntimeException();
    }
    
    @Inject(
        method = "Lcom/mojang/blaze3d/platform/GlStateManager;_enableCull()V",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void onEnableCull(CallbackInfo ci) {
        if (RenderStates.shouldForceDisableCull) {
            _disableCull();
            ci.cancel();
        }
    }
    
    // Immersive Aeronautics: the pool that handed out buffer and vertex array names from one batch
    // (_glGenBuffers, _glGenVertexArrays) was moved to ImmPtlViewArea's own columns (IPSectionGlNames).
    // Cancelling them here at HEAD skipped other mods' wraps inside them: Veil makes them create objects
    // (glCreateBuffers) and fills those with direct state access at once, which failed on a bare pooled
    // name and crashed the driver at the draw.
}
