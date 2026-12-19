/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import qouteall.imm_ptl.core.IPCGlobal;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * RenderScale draws the world into its own target at a scaled resolution: {@code setShouldScale(true)} (on
 * {@code CommonClass} up to 1.3.x, on {@code RenderScale} since 1.4)
 * at the head of {@code GameRenderer.renderLevel} puts that target in {@code Minecraft.mainRenderTarget} (and scales
 * {@code Window.getWidth/getHeight}), and {@code setShouldScale(false)} at its return puts the window's target back
 * and blits the scaled image onto it. It assumes one {@code renderLevel} per frame.
 * <p>
 * Every portal view (and GUI portal) is another {@code renderLevel} inside the outer one. The end of the first view
 * handed the window's target back and blitted a half-drawn frame onto it; the rest of the outer world was drawn
 * unscaled on top, and the next view swapped the scaled target in again. The scaled target also has no stencil
 * buffer, and the portal renderer had set up its stencil on the window's target before the swap, so nothing clipped
 * the views to their portals.
 * <p>
 * Inside our world renders RenderScale's switch is left alone, so its target is the canvas for the whole frame and
 * is handed back and blitted once, after the outer world. When it swaps its target in at the start of the frame, the
 * portal renderer's per-frame setup runs again on that target (the stencil buffer on and cleared, the renderer's
 * buffers sized to it), as it ran on the window's target a moment before.
 */
@Pseudo
@Mixin(targets = {"dev.zelo.renderscale.CommonClass", "dev.zelo.renderscale.RenderScale"}, remap = false)
public class MixinRenderScale_OneCanvasPerFrame {
    @Unique
    private static final Logger ip_LOGGER = LogUtils.getLogger();
    @Unique
    private static RenderTarget ip_targetBeforeSwitch;
    @Unique
    private static boolean ip_logged;

    @Inject(method = "setShouldScale(Z)V", at = @At("HEAD"), cancellable = true, require = 0)
    private void ip_onlyAroundOuterWorld(boolean shouldScale, CallbackInfo ci) {
        if (WorldRenderInfo.isRendering()) {
            ci.cancel();
            return;
        }
        ip_targetBeforeSwitch = Minecraft.getInstance().getMainRenderTarget();
    }

    @Inject(method = "setShouldScale(Z)V", at = @At("TAIL"), require = 0)
    private void ip_prepareScaledTarget(boolean shouldScale, CallbackInfo ci) {
        RenderTarget before = ip_targetBeforeSwitch;
        ip_targetBeforeSwitch = null;
        if (!shouldScale || IPCGlobal.renderer == null) {
            return;
        }
        if (Minecraft.getInstance().getMainRenderTarget() != before) {
            IPCGlobal.renderer.prepareRendering();
            if (!ip_logged) {
                ip_logged = true;
                ip_LOGGER.info("[IPR] RenderScale: its scaled target holds the whole frame, portal views included");
            }
        }
    }
}
