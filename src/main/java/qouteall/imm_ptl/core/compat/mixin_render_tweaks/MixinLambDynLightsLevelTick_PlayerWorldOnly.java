/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps LambDynamicLights' per-tick update to the player's own world.
 * <p>
 * LambDynamicLights runs its update from {@code ClientLevel.tickEntities} (HEAD and TAIL), assuming one client world:
 * it rebuilds the spatial lookup, drops every light behaviour that reports itself removed, and schedules section
 * rebuilds against {@code Minecraft.levelRenderer}. IP also ticks the other loaded worlds, with {@code Minecraft.level}
 * and the level renderer switched to each ({@code ClientWorldLoader.tickRemoteWorld}), so with a portal to another
 * dimension loaded the update ran again for that world. Behaviours that check {@code Minecraft.level} to know whether
 * they still belong (Contraption Lights' ship lights) reported themselves removed there and were dropped for good,
 * while their owner still held them and never added them again. Rebuilds queued for sections off screen could also
 * land in the other dimension's renderer.
 * <p>
 * Light sources are not per world in LambDynamicLights, so one update per tick, in the player's world, is all it
 * expects.
 */
@Mixin(
    targets = "dev.lambdaurora.lambdynlights.LambDynLights",
    remap = false
)
public class MixinLambDynLightsLevelTick_PlayerWorldOnly {
    @Unique
    private static final Logger ip_LOGGER = LogUtils.getLogger();

    @Unique
    private static boolean ip_logged = false;

    @Inject(
        method = "onStartLevelTick",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void ip_startPlayerWorldOnly(CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.level != mc.player.level()) {
            ip_skip(ci);
        }
    }

    @Inject(
        method = "onEndLevelTick",
        at = @At("HEAD"),
        cancellable = true,
        require = 0
    )
    private void ip_endPlayerWorldOnly(ClientLevel level, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && level != mc.player.level()) {
            ip_skip(ci);
        }
    }

    @Unique
    private static void ip_skip(CallbackInfo ci) {
        if (!ip_logged) {
            ip_logged = true;
            ip_LOGGER.info("[IPR] keeping LambDynamicLights' level tick to the player's world");
        }
        ci.cancel();
    }
}
