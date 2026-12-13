/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.networking;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.network.PacketRedirection;

import java.util.List;

/**
 * Newer NeoForge 21.1 builds (after 21.1.152) include {@code AttachmentSync}, which broadcasts
 * synced data-attachment updates directly via {@code player.connection.send(packet)} to players
 * returned by {@code ChunkMap#getPlayersWatching} and {@code ChunkMap#getPlayers}. Because IP
 * widens those recipient lists to include players viewing entities, chunks and block entities
 * through portals from other dimensions, sending the payload without IP's dimension redirect makes
 * the client look up the target in the player's own dimension instead of the portal-side dimension,
 * dropping the attachment and spamming {@code Received synced attachments from unknown entity}
 * warnings.
 * <p>
 * Wrapping the inner {@code syncUpdate} and {@code send} calls rather than the outer entry points
 * keeps unsynced attachments (whose {@code syncHandler == null} exits early) and empty recipient
 * lists off the redirection path, avoiding per-mutation overhead and off-thread redirect warnings
 * when worker threads touch unsynced attachments.
 * <p>
 * {@code @Pseudo} with {@code require = 0} because we compile against NeoForge 21.1.152 where
 * {@code AttachmentSync} does not exist yet; on newer NeoForge 21.1 builds all hooks apply at load
 * time.
 */
@Pseudo
@Mixin(targets = "net.neoforged.neoforge.attachment.AttachmentSync", remap = false)
public class MixinNeoForgeAttachmentSync_Redirect {

    @WrapOperation(
        method = {
            "syncEntityUpdate(Lnet/minecraft/world/entity/Entity;Lnet/neoforged/neoforge/attachment/AttachmentType;)V",
            "syncBlockEntityUpdate(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/neoforged/neoforge/attachment/AttachmentType;)V",
            "syncLevelUpdate(Lnet/minecraft/server/level/ServerLevel;Lnet/neoforged/neoforge/attachment/AttachmentType;)V"
        },
        at = @At(
            value = "INVOKE",
            target = "Lnet/neoforged/neoforge/attachment/AttachmentSync;syncUpdate(Lnet/neoforged/neoforge/attachment/AttachmentHolder;Lnet/neoforged/neoforge/attachment/AttachmentType;Ljava/util/List;)V"
        ),
        require = 0
    )
    private static void ip_redirectHolderAttachmentUpdate(
        AttachmentHolder holder, AttachmentType<?> type, List<ServerPlayer> players, Operation<Void> original
    ) {
        ServerLevel level = players.isEmpty() ? null : ip_levelOf(holder);
        if (level != null) {
            PacketRedirection.withForceRedirect(level, () -> original.call(holder, type, players));
        } else {
            original.call(holder, type, players);
        }
    }

    @WrapOperation(
        method = "syncChunkUpdate(Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/neoforged/neoforge/attachment/AttachmentHolder$AsField;Lnet/neoforged/neoforge/attachment/AttachmentType;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/neoforged/neoforge/attachment/AttachmentSync;syncUpdate(Lnet/neoforged/neoforge/attachment/AttachmentHolder;Lnet/neoforged/neoforge/attachment/AttachmentType;Ljava/util/List;)V"
        ),
        require = 0
    )
    private static void ip_redirectChunkAttachmentUpdate(
        AttachmentHolder holder, AttachmentType<?> type, List<ServerPlayer> players, Operation<Void> original,
        @Local(argsOnly = true) LevelChunk chunk
    ) {
        if (!players.isEmpty() && chunk.getLevel() instanceof ServerLevel level) {
            PacketRedirection.withForceRedirect(level, () -> original.call(holder, type, players));
        } else {
            original.call(holder, type, players);
        }
    }

    @WrapOperation(
        method = "onChunkSent(Lnet/neoforged/neoforge/event/level/ChunkWatchEvent$Sent;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/network/ServerGamePacketListenerImpl;send(Lnet/minecraft/network/protocol/Packet;)V"
        ),
        require = 0
    )
    private static void ip_redirectChunkSentAttachments(
        ServerGamePacketListenerImpl connection, Packet<?> packet, Operation<Void> original,
        @Local(argsOnly = true) ChunkWatchEvent.Sent event
    ) {
        PacketRedirection.withForceRedirect(event.getLevel(), () -> original.call(connection, packet));
    }

    @Unique
    private static ServerLevel ip_levelOf(AttachmentHolder holder) {
        if (holder instanceof ServerLevel level) {
            return level;
        }
        if (holder instanceof Entity entity && entity.level() instanceof ServerLevel level) {
            return level;
        }
        if (holder instanceof BlockEntity blockEntity && blockEntity.getLevel() instanceof ServerLevel level) {
            return level;
        }
        return null;
    }
}
