/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.compat.mixin_sable;

import iprevamped.api.IPPortalViewersAPI;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Shield Generators sends a shield impact (the flash and ripple on the field) to the players tracking the generator's
 * chunk, raw. For a generator on a ship that is a plot chunk of the ship's dimension, so a player who sees the ship
 * through a portal never got it, or got it applied to their own world. Here it goes out through {@link IPPortalViewersAPI}
 * (as another mod would send it), so it also reaches the players who see the generator through a portal,
 * dimension-tagged; the client handler reads the redirected world ({@code MixinShieldImpactPayload_RedirectedLevel}).
 */
@Mixin(targets = "com.anton.shieldgenerators.ShieldImpactPayload", remap = false)
public class MixinShieldImpactPayload_PortalViewers {
    @Redirect(method = "send", at = @At(value = "INVOKE",
            target = "Lnet/neoforged/neoforge/network/PacketDistributor;sendToPlayersTrackingChunk(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;[Lnet/minecraft/network/protocol/common/custom/CustomPacketPayload;)V"),
            require = 0)
    private static void ip_sendToPortalViewers(final ServerLevel level, final ChunkPos chunk, final CustomPacketPayload payload,
                                               final CustomPacketPayload[] more) {
        if (more.length > 0) {
            PacketDistributor.sendToPlayersTrackingChunk(level, chunk, payload, more);
            return;
        }
        IPPortalViewersAPI.send(level, chunk.getWorldPosition(), payload);
    }
}
