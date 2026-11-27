/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.entity_sync;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla's tracker sends a player who is no longer among an entity's riders their own position, so a client that
 * dismounted puts them where the server has them. A player who rides another entity already does not need it: moving
 * onto that one sent what it needed, and IP moves riders from one vehicle to the next without a position packet
 * (a seated rider crossing a portal on their client). Sent a tick later, the position put the rider where the server's
 * seat is for a frame, and when that was back over the portal their client crossed back.
 */
@Mixin(ServerEntity.class)
public abstract class MixinServerEntity_SwitchedVehicle {
    /** The lambda captures nothing, so it is static: a player left this entity's riders, and rides another if any. */
    @WrapWithCondition(method = "lambda$sendChanges$0", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;teleport(DDDFF)V"), require = 0)
    private static boolean ip_skipForRiderOfAnother(final ServerGamePacketListenerImpl connection, final double x, final double y,
                                             final double z, final float yaw, final float pitch) {
        return connection.player.getVehicle() == null;
    }
}
