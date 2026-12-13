/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.PostChain;
import net.minecraft.client.renderer.PostPass;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.render.context_management.PortalRendering;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Keeps full-screen post effects out of portal passes, whichever mod runs them and from wherever: a {@link PostChain}
 * with a pass that writes to its screen target ({@code minecraft:main}) is not processed while a portal's view is
 * drawn. {@link PostPass#process} clears its output (colour and depth) before drawing, and a clear ignores IP's portal
 * stencil, so such a chain run in a portal pass wiped the frame around the portal (with the framebuffer renderer, the
 * outer frame drawn so far). The main pass applies the effect to the whole screen, portal included; the portal's view
 * shows without it. Chains drawing only into their own targets (vanilla's entity outline) are left alone; vanilla's
 * transparency chain is already set aside in portal passes ({@code MyGameRenderer}). Each skipped chain is logged once
 * by name.
 */
@Mixin(PostChain.class)
public abstract class MixinPostChain_PortalPassSkip {
    private static final Logger ip_LOGGER = LogUtils.getLogger();
    private static final Set<String> ip_loggedSkips = ConcurrentHashMap.newKeySet();

    @Shadow
    @Final
    private RenderTarget screenTarget;

    @Shadow
    @Final
    private List<PostPass> passes;

    @Shadow
    public abstract String getName();

    @Inject(method = "process", at = @At("HEAD"), cancellable = true)
    private void ip_skipScreenEffectInPortalPass(float partialTick, CallbackInfo ci) {
        if (!PortalRendering.isRendering()) {
            return;
        }
        for (PostPass pass : passes) {
            if (pass.outTarget == screenTarget) {
                if (ip_loggedSkips.add(getName())) {
                    ip_LOGGER.info("[IPR] post effect {} draws onto the screen: skipped in portal views", getName());
                }
                ci.cancel();
                return;
            }
        }
    }
}
