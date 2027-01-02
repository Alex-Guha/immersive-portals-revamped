/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.position_sync;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.ducks.IEPlayerPositionLookS2CPacket;

/**
 * Puts the player's dimension into the position packets {@code teleport} sends. Priority 2000: Mixin refuses an
 * injection at a call inside a method that another mod overwrites at the same or a higher priority, even with {@code
 * require = 0}, and the game crashes.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 2000)
public class MixinServerGamePacketListenerImpl_TeleportDimension {
    @Shadow
    public ServerPlayer player;
    
    @WrapOperation(
        method = "teleport(DDDFFLjava/util/Set;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"
        )
    )
    private void ip_stampPlayerDimension(
        ServerGamePacketListenerImpl connection, Packet<?> packet, Operation<Void> original
    ) {
        if (packet instanceof ClientboundPlayerPositionPacket) {
            ((IEPlayerPositionLookS2CPacket) packet).ip_setPlayerDimension(player.level().dimension());
        }
        original.call(connection, packet);
    }
}
