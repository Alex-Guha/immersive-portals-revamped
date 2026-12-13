/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps Living Horizons' client tick to the player's own world. It runs from {@code ClientLevel.tick} (TAIL) and works
 * on {@code Minecraft.level} and the main camera: grass tufts, ripples, wildlife, footprints, fog and atmosphere
 * smoothing around the player. IP also ticks the other loaded worlds, with {@code Minecraft.level} switched to each
 * ({@code ClientWorldLoader.tickRemoteWorld}), so it ran once per world each tick. Its grass tufts clear themselves
 * whenever the level changes, so they were rebuilt in the other world around the player's coordinates and removed again
 * every tick (grass flickering through a portal), and its fog and atmosphere eased toward each world in turn.
 */
@Mixin(
    targets = "dev.thekryzzz.livinghorizons.client.LivingHorizonsClient",
    remap = false
)
public class MixinLivingHorizonsClientTick_PlayerWorldOnly {
    @Unique
    private static final Logger ip_LOGGER = LogUtils.getLogger();

    @Unique
    private static boolean ip_logged = false;

    @Inject(
        method = "tick",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private static void ip_playerWorldOnly(Minecraft mc, CallbackInfo ci) {
        if (mc.player == null || mc.level == mc.player.level()) {
            return;
        }
        if (!ip_logged) {
            ip_logged = true;
            ip_LOGGER.info("[IPR] keeping Living Horizons' client tick to the player's world");
        }
        ci.cancel();
    }
}
