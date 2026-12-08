/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_render_tweaks;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.compat.IPSoundThreadLevel;

/**
 * Gives Spectrum's (1.13.1) Deeper Down reverb only to sounds in the player's own world.
 * <p>
 * {@code DimensionReverb.SourceEffects.tick} runs on the sound thread when a sound starts and every tick after, and
 * when {@code Minecraft.level} is the Deeper Down it replaces the sound's direct filter and sends it, unfiltered,
 * into a long reverb. That reverb is not faded with distance, so a sound started while Immersive Portals had the
 * Deeper Down swapped in (a dimension stack with it in the stack) could be heard from anywhere, with Sound Physics
 * Remastered's wider hearing range most of all: cave mobs far below the player echoed on the surface.
 */
@Mixin(
    targets = "de.dafuqs.spectrum.sound.DimensionReverb$SourceEffects",
    remap = false
)
public class MixinSpectrumDimensionReverb_PlayerLevel {
    @WrapOperation(
        method = "tick",
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;level:Lnet/minecraft/client/multiplayer/ClientLevel;"
        ),
        require = 0
    )
    private static ClientLevel ip_playerLevel(Minecraft minecraft, Operation<ClientLevel> original) {
        return IPSoundThreadLevel.forSounds(minecraft, original.call(minecraft), "Spectrum's dimension reverb");
    }
}
