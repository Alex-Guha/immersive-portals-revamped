/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.mojang.logging.LogUtils;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import qouteall.imm_ptl.core.render.context_management.WorldRenderInfo;

/**
 * Keeps Create: Atmospherics' (2.1.0) shore wave simulation to the player's own view.
 * <p>
 * {@code ShoreSim} simulates the water along shores in one box around one camera, in static fields, and
 * {@code OceanWaveRenderer} calls {@code ShoreSim.prepare} at {@code AFTER_SKY} of every world render, portal views
 * included. A portal view's camera is in another place, often in another world, where the simulation is not wanted:
 * {@code prepare} then dropped it (waiting on the render thread for its background step) and the player's view rebuilt
 * it from scratch (a scan of every shore column) in the next frame. With one portal in view that was about half the
 * render thread (Iris Xe: 60 fps to under 20).
 * <p>
 * In a portal view {@code prepare} now changes nothing and answers what the player's view decided. The shore data
 * stays the player's: the player's own water, drawn after the portal views, keeps it, and portal views show shore
 * waves only where they look at the player's own shore.
 */
@Mixin(
    targets = "com.enzonic.aeronauticswinds.client.ocean.ShoreSim",
    remap = false
)
public class MixinAtmosphericsShoreSim_PlayerViewOnly {
    @Shadow
    private static boolean live;

    @Unique
    private static final Logger ip_LOGGER = LogUtils.getLogger();

    @Unique
    private static boolean ip_logged = false;

    @Inject(
        method = "prepare",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private static void ip_playerViewOnly(RenderLevelStageEvent event, CallbackInfoReturnable<Boolean> cir) {
        if (!WorldRenderInfo.isRendering()) {
            return;
        }
        if (!ip_logged) {
            ip_logged = true;
            ip_LOGGER.info("[IPAtmospherics] keeping Create: Atmospherics' shore simulation to the player's view");
        }
        cir.setReturnValue(live);
    }
}
