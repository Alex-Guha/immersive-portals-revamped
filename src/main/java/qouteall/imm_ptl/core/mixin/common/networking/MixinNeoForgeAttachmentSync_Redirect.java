/*
 * Immersive Portals Revamped, 2026 (PolyForm Shield License 1.0.0). See NOTICE and LICENSE.
 */
package qouteall.imm_ptl.core.mixin.common.networking;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.attachment.AttachmentHolder;
import net.neoforged.neoforge.attachment.AttachmentSync;
import net.neoforged.neoforge.attachment.AttachmentType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import qouteall.imm_ptl.core.chunk_loading.IPLevelAttachments;
import qouteall.imm_ptl.core.network.PacketRedirection;

import java.util.List;

/**
 * NeoForge's {@link AttachmentSync} broadcasts
 * synced data-attachment updates directly via {@code player.connection.send(packet)} to players
 * returned by {@code ChunkMap#getPlayersWatching} and {@code ChunkMap#getPlayers}. Because IP
 * widens those recipient lists to include players viewing entities, chunks and block entities
 * through portals from other dimensions, sending the payload without IP's dimension redirect makes
 * the client look up the target in the player's own dimension instead of the portal-side dimension,
 * dropping the attachment and spamming {@code Received synced attachments from unknown entity}
 * warnings.
 * <p>
 * A world's own attachments are sent by IP as well ({@link IPLevelAttachments}): NeoForge sends them only on login and
 * on a vanilla dimension change. The attachments sent with a chunk ({@code onChunkSent}) need nothing: IP sends every chunk inside the redirection
 * of its dimension ({@code PlayerChunkLoading.sendChunkPacket}), and those of an entity go in its pairing bundle.
 * <p>
 * Wrapping the inner {@code syncUpdate} calls rather than the outer entry points
 * keeps unsynced attachments (whose {@code syncHandler == null} exits early) and empty recipient
 * lists off the redirection path, avoiding per-mutation overhead and off-thread redirect warnings
 * when worker threads touch unsynced attachments.
 */
@Mixin(value = AttachmentSync.class, remap = false)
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
        )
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
        )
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

    /**
     * A world's attachment changes go to the players in it, and also to those who see it through a portal
     * ({@link IPLevelAttachments}).
     */
    @ModifyExpressionValue(
        method = "syncLevelUpdate(Lnet/minecraft/server/level/ServerLevel;Lnet/neoforged/neoforge/attachment/AttachmentType;)V",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;players()Ljava/util/List;"
        )
    )
    private static List<ServerPlayer> ip_addPortalViewers(List<ServerPlayer> inLevel, @Local(argsOnly = true) ServerLevel level) {
        return IPLevelAttachments.withPortalViewers(level, inLevel);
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
