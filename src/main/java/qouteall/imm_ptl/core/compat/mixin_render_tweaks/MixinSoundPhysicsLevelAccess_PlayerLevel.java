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
 * Makes Sound Physics Remastered (1.5.2) raytrace sounds in the player's own world.
 * <p>
 * It works out a sound's reverb and occlusion when the sound starts, on the sound thread, in a copy of the level that
 * {@code getClientLevelProxy} reads from {@code Minecraft.level}. Immersive Portals sets {@code Minecraft.level} to
 * other dimensions for a moment while it handles their packets, ticks them and renders portal views, so a sound
 * starting then was raytraced in another dimension at the player's coordinates: under a dimension stack's cave
 * dimension, ordinary sounds echoed as if in its caves. See {@link IPSoundThreadLevel}.
 */
@Mixin(
    targets = "com.sonicether.soundphysics.utils.LevelAccessUtils",
    remap = false
)
public class MixinSoundPhysicsLevelAccess_PlayerLevel {
    @WrapOperation(
        method = "getClientLevelProxy",
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/client/Minecraft;level:Lnet/minecraft/client/multiplayer/ClientLevel;"
        ),
        require = 0
    )
    private static ClientLevel ip_playerLevel(Minecraft minecraft, Operation<ClientLevel> original) {
        return IPSoundThreadLevel.forSounds(minecraft, original.call(minecraft), "Sound Physics Remastered");
    }
}
