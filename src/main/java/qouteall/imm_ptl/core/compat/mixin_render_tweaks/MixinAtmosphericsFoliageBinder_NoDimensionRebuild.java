/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Works around an issue in Create: Atmospherics (2.1.0): delete this mixin once Atmospherics no longer rebuilds
 * every chunk when the player's dimension changes.
 * <p>
 * {@code SeasonalFoliageBinder.bindIfNeeded} runs every client tick. When {@code Minecraft.level}'s dimension differs
 * from the one it last bound for, it registers its seasonal leaf and grass colours again and calls
 * {@code LevelRenderer.allChanged()}. The colours it registers are the same either way: the same providers, on the
 * blocks of its own block tags, which are the same in every dimension, and the providers read the level they are
 * given when a chunk is meshed. So that rebuild changes nothing. In vanilla it goes unnoticed, as a dimension change
 * already rebuilds everything behind its loading screen; with seamless crossings it is the whole cost of a crossing:
 * IP reloads every dimension's renderer on {@code allChanged}, which remeshes all of them and relinks the chunk
 * shaders (about a second on slower machines).
 * <p>
 * Only the rebuild after a rebind is skipped, and only once Atmospherics has bound in this world: the first bind
 * after joining a world (when the server's tags have arrived) and the rebuild when its own settings change are kept.
 */
@Mixin(
    targets = "com.enzonic.aeronauticswinds.client.SeasonalFoliageBinder",
    remap = false
)
public class MixinAtmosphericsFoliageBinder_NoDimensionRebuild {
    @Unique
    private static final Logger ip_LOGGER = LogUtils.getLogger();

    // Mirrors Atmospherics' own "bound" flag: set at its first rebuild in a world, cleared while no world is loaded
    @Unique
    private static boolean ip_boundInWorld = false;

    @Unique
    private static boolean ip_logged = false;

    @Inject(
        method = "bindIfNeeded",
        at = @At("HEAD"),
        require = 0
    )
    private static void ip_onBindCheck(CallbackInfoReturnable<Integer> cir) {
        if (Minecraft.getInstance().level == null) {
            ip_boundInWorld = false;
        }
    }

    // ordinal 0 is the rebuild after a change of Atmospherics' own settings, kept as it is
    @WrapOperation(
        method = "bindIfNeeded",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/LevelRenderer;allChanged()V",
            ordinal = 1
        ),
        require = 0
    )
    private static void ip_skipDimensionRebuild(LevelRenderer levelRenderer, Operation<Void> original) {
        if (!ip_boundInWorld) {
            ip_boundInWorld = true;
            original.call(levelRenderer);
            return;
        }
        if (!ip_logged) {
            ip_logged = true;
            ip_LOGGER.info("[IPAtmospherics] skipped Create: Atmospherics' chunk rebuild on a dimension change " +
                "(its foliage colours do not change with the dimension)");
        }
    }
}
