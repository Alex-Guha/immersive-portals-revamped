/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.logging.LogUtils;
import net.neoforged.fml.ModList;
import org.slf4j.Logger;

/**
 * Tells Veil (bundled in Sable) when the main framebuffer was recreated outside a window resize.
 * <p>
 * The portal renderers turn the main framebuffer's stencil on and off ({@code RendererUsingStencil} on,
 * {@code IrisPortalRenderer} off), which recreates its textures. Veil's first-person framebuffer, which draws the hand
 * while no shader pack is loaded, wraps the main colour texture and is remade only on a window resize or a change of
 * size or stencil. After a shader pack was turned on and off, size and stencil match again and the deleted texture's
 * name is usually reused, so Veil kept drawing the hand into the orphaned old texture. Veil's own resize handling
 * drops every framebuffer that wraps the main one: run it.
 */
public final class IPVeilCompat {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean VEIL = ModList.get().isLoaded("veil");
    private static boolean failed;

    private IPVeilCompat() {
    }

    /** The main framebuffer's textures were just recreated at its current size. */
    public static void onMainTargetRecreated(RenderTarget mainTarget) {
        if (!VEIL || failed) {
            return;
        }
        try {
            Impl.resize(mainTarget.width, mainTarget.height);
        }
        catch (Throwable t) {
            failed = true;
            LOGGER.error("[IPA] Could not tell Veil that the main framebuffer was recreated", t);
        }
    }

    /** Kept apart so that Veil's classes are loaded only when Veil is present. */
    private static final class Impl {
        static void resize(int width, int height) {
            foundry.veil.api.client.render.VeilRenderSystem.resize(width, height);
        }
    }
}
