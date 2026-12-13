/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.client.sync;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.handlers.ClientPayloadHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.ClientWorldLoader;

/**
 * Newer NeoForge 21.1 builds (after 21.1.152) handle {@code SyncAttachmentsPayload} in
 * {@link ClientPayloadHandler} by resolving entity, block entity, chunk and level targets via
 * {@code context.player().level()}. When IP handles a redirected packet for a portal-side
 * dimension, {@link Minecraft#level} is switched to that dimension's {@link ClientLevel} while
 * {@code player.level()} stays on the player's own dimension, so lookups fail (or hit the wrong
 * dimension's coordinates) and log
 * {@code Received synced attachments from unknown entity/block entity/chunk}. Resolve against the
 * switched client level while IP has the client world switched.
 * <p>
 * {@code require = 0} because we compile against NeoForge 21.1.152 where
 * {@code SyncAttachmentsPayload} does not exist yet.
 */
@Mixin(value = ClientPayloadHandler.class, remap = false)
public class MixinNeoForgeClientPayloadHandler_RedirectedAttachments {

    @WrapOperation(
        method = "handle(Lnet/neoforged/neoforge/network/payload/SyncAttachmentsPayload;Lnet/neoforged/neoforge/network/handling/IPayloadContext;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Player;level()Lnet/minecraft/world/level/Level;"
        ),
        require = 0
    )
    private static Level ip_resolveAttachmentTargetLevel(Player player, Operation<Level> original) {
        if (ClientWorldLoader.getIsWorldSwitched()) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level != null) {
                return level;
            }
        }
        return original.call(player);
    }
}
